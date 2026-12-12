package fidebank.servidor.datos;

import fidebank.comun.ExcepcionInterna;
import fidebank.comun.Protocolo;
import fidebank.modelo.Cliente;
import fidebank.modelo.Cuenta;
import fidebank.modelo.Deposito;
import fidebank.modelo.FabricaTransaccion;
import fidebank.modelo.Retiro;
import fidebank.modelo.Transaccion;
import fidebank.modelo.Transferencia;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Acceso a los datos (DAO): es la única clase que escribe sentencias SQL. SistemaCajero valida las reglas del negocio y le pide a esta clase
 * leer o guardar en la base de datos.
 *
 * Concurrencia: el servidor atiende a varios cajeros al mismo tiempo, cada uno en su hilo, y todos usan estos métodos a la vez. Por eso:
 * - Cada operación usa su propia conexión y se ejecuta dentro de una transacción SQL (commit si todo salió bien, rollback si algo falló), así un retiro
 *   o una transferencia nunca quedan a medias.
 * - El saldo se modifica con un UPDATE condicionado (por ejemplo "SALDO = SALDO - ? ... AND SALDO >= ?"), que es atómico: la base de datos bloquea la fila
 *   mientras lo ejecuta, entonces dos retiros simultáneos no pueden gastar el mismo dinero.
 * - En las transferencias se actualizan primero las cuentas en orden de número de cuenta, para que dos transferencias cruzadas (A hacia B y B hacia A) no se
 *   queden esperando una a la otra (deadlock). Si aun así la base de datos detecta un bloqueo (estado SQL 40xxx), la transacción se reintenta.
 */
public class CajeroDAO {

    //Cantidad de veces que se reintenta una transacción cuando la base de datos la cancela por un bloqueo entre hilos
    private static final int REINTENTOS = 3;

    //Estados SQL de Derby que se tratan de forma especial
    private static final String ESTADO_DUPLICADO = "23505";
    private static final String ESTADO_FUERA_DE_RANGO = "22003";

    private final SecureRandom aleatorio = new SecureRandom();

    /**
     * Una operación que usa una conexión dentro de una transacción y devuelve un resultado.
     */
    @FunctionalInterface
    private interface Operacion<T> {
        T ejecutar(Connection con) throws SQLException, ExcepcionInterna;
    }

    // ------------------------------------------------------------------ Clientes y cuentas

    /**
     * Crea una cuenta nueva con saldo de cero. Si la cédula ya pertenece a un cliente registrado la cuenta se asocia a ese cliente, si no se registra el cliente.
     * El número de cuenta (4 dígitos) se sortea, y si ya existe la base de datos rechaza el INSERT (llave primaria repetida) y se sortea otro.
     */
    public Cuenta crearCuenta(Cliente cliente, String pin) throws ExcepcionInterna {
        String[] pinProtegido = Seguridad.protegerPin(pin);

        for (int intento = 0; intento < 50; intento++) {
            String numero = String.format("%04d", aleatorio.nextInt(10000));
            try {
                return enTransaccion(con -> {
                    Cliente titular = buscarCliente(con, cliente.getCedula());
                    if (titular == null) {
                        insertarCliente(con, cliente);
                        titular = cliente;
                    }
                    try (PreparedStatement ps = con.prepareStatement(
                            "INSERT INTO CUENTA (NUMERO_CUENTA, CEDULA, PIN_SALT, PIN_HASH, SALDO) VALUES (?, ?, ?, ?, 0)")) {
                        ps.setString(1, numero);
                        ps.setString(2, titular.getCedula());
                        ps.setString(3, pinProtegido[0]);
                        ps.setString(4, pinProtegido[1]);
                        ps.executeUpdate();
                    }
                    return new Cuenta(numero, titular, 0);
                });
            } catch (SQLException e) {
                // Llave repetida: el número de cuenta ya existe (o dos hilos registraron la misma cédula a la vez), se vuelve a intentar
                if (!ESTADO_DUPLICADO.equals(e.getSQLState())) {
                    throw errorBD(e);
                }
            }
        }
        throw new ExcepcionInterna("No se pudo generar un número de cuenta, intente de nuevo");
    }

    /**
     * Busca la cuenta y verifica el PIN con el hash guardado. El mensaje es el mismo si falla la cuenta o el PIN, para no dar pistas de cuál es el incorrecto.
     */
    public Cuenta autenticar(String numeroCuenta, String pin) throws ExcepcionInterna {
        return ejecutar(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT C.NUMERO_CUENTA, C.PIN_SALT, C.PIN_HASH, C.SALDO, L.CEDULA, L.NOMBRE, L.APELLIDOS, L.TELEFONO "
                            + "FROM CUENTA C JOIN CLIENTE L ON C.CEDULA = L.CEDULA WHERE C.NUMERO_CUENTA = ?")) {
                ps.setString(1, numeroCuenta);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next() || pin == null || !Seguridad.verificarPin(pin, rs.getString("PIN_SALT"), rs.getString("PIN_HASH"))) {
                        throw new ExcepcionInterna("Número de cuenta o PIN incorrecto");
                    }
                    return new Cuenta(rs.getString("NUMERO_CUENTA"), clienteDe(rs), rs.getBigDecimal("SALDO").doubleValue());
                }
            }
        });
    }

    /**
     * Devuelve la cuenta con ese número (sin verificar PIN), o null si no existe. Se usa para validar la cuenta destino de una transferencia.
     */
    public Cuenta buscarCuenta(String numeroCuenta) throws ExcepcionInterna {
        return ejecutar(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT C.NUMERO_CUENTA, C.SALDO, L.CEDULA, L.NOMBRE, L.APELLIDOS, L.TELEFONO "
                            + "FROM CUENTA C JOIN CLIENTE L ON C.CEDULA = L.CEDULA WHERE C.NUMERO_CUENTA = ?")) {
                ps.setString(1, numeroCuenta);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? new Cuenta(rs.getString("NUMERO_CUENTA"), clienteDe(rs), rs.getBigDecimal("SALDO").doubleValue()) : null;
                }
            }
        });
    }

    public int contarCuentas() throws ExcepcionInterna {
        return ejecutar(con -> {
            try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM CUENTA")) {
                rs.next();
                return rs.getInt(1);
            }
        });
    }

    // ------------------------------------------------------------------ Transacciones

    /**
     * Retira el monto de la cuenta y guarda la transacción. Si el saldo no alcanza el UPDATE no modifica ninguna fila y se lanza ExcepcionInterna.
     */
    public Transaccion retirar(String numeroCuenta, double monto) throws ExcepcionInterna {
        BigDecimal valor = dinero(monto);
        return ejecutar(con -> {
            debitar(con, numeroCuenta, valor);
            double saldo = leerSaldo(con, numeroCuenta);
            return registrar(con, Retiro.TIPO, valor, numeroCuenta, null, saldo);
        });
    }

    /**
     * Suma el monto a la cuenta y guarda la transacción.
     */
    public Transaccion depositar(String numeroCuenta, double monto) throws ExcepcionInterna {
        BigDecimal valor = dinero(monto);
        return ejecutar(con -> {
            acreditar(con, numeroCuenta, valor);
            double saldo = leerSaldo(con, numeroCuenta);
            return registrar(con, Deposito.TIPO, valor, numeroCuenta, null, saldo);
        });
    }

    /**
     * Pasa el monto de una cuenta a otra y guarda la transacción, todo en una sola transacción SQL: o se hacen el débito, el crédito y el registro,
     * o no se hace nada. Las cuentas se actualizan en orden de número de cuenta para evitar bloqueos cruzados entre hilos.
     */
    public Transaccion transferir(String cuentaOrigen, String cuentaDestino, double monto) throws ExcepcionInterna {
        BigDecimal valor = dinero(monto);
        return ejecutar(con -> {
            if (cuentaOrigen.compareTo(cuentaDestino) < 0) {
                debitar(con, cuentaOrigen, valor);
                acreditar(con, cuentaDestino, valor);
            } else {
                acreditar(con, cuentaDestino, valor);
                debitar(con, cuentaOrigen, valor);
            }
            double saldo = leerSaldo(con, cuentaOrigen);
            return registrar(con, Transferencia.TIPO, valor, cuentaOrigen, cuentaDestino, saldo);
        });
    }

    /**
     * Busca una transacción por su número, si no existe lanza ExcepcionInterna. Según la columna TIPO crea la subclase que corresponde.
     */
    public Transaccion buscarTransaccion(int idTransaccion) throws ExcepcionInterna {
        return ejecutar(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT ID_TRANSACCION, TIPO, FECHA_HORA, MONTO, CUENTA_ORIGEN, CUENTA_DESTINO, SALDO_RESULTANTE FROM TRANSACCION WHERE ID_TRANSACCION = ?")) {
                ps.setInt(1, idTransaccion);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new ExcepcionInterna("No se encontró la transacción");
                    }
                    return transaccionDe(rs);
                }
            }
        });
    }

    /**
     * Devuelve las transacciones en las que participa la cuenta, ya sea como origen (retiros, depósitos y transferencias enviadas) o como destino
     * (transferencias recibidas), la más reciente primero. Devuelve como máximo las últimas Protocolo.MAX_HISTORIAL.
     */
    public List<Transaccion> listarTransacciones(String numeroCuenta) throws ExcepcionInterna {
        return ejecutar(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT ID_TRANSACCION, TIPO, FECHA_HORA, MONTO, CUENTA_ORIGEN, CUENTA_DESTINO, SALDO_RESULTANTE FROM TRANSACCION "
                            + "WHERE CUENTA_ORIGEN = ? OR CUENTA_DESTINO = ? ORDER BY FECHA_HORA DESC, ID_TRANSACCION DESC")) {
                ps.setString(1, numeroCuenta);
                ps.setString(2, numeroCuenta);
                ps.setMaxRows(Protocolo.MAX_HISTORIAL);
                List<Transaccion> lista = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        lista.add(transaccionDe(rs));
                    }
                }
                return lista;
            }
        });
    }

    // ------------------------------------------------------------------ Apoyo (SQL)

    private void debitar(Connection con, String numeroCuenta, BigDecimal monto) throws SQLException, ExcepcionInterna {
        try (PreparedStatement ps = con.prepareStatement("UPDATE CUENTA SET SALDO = SALDO - ? WHERE NUMERO_CUENTA = ? AND SALDO >= ?")) {
            ps.setBigDecimal(1, monto);
            ps.setString(2, numeroCuenta);
            ps.setBigDecimal(3, monto);
            if (ps.executeUpdate() == 0) {
                throw new ExcepcionInterna("Saldo insuficiente");
            }
        }
    }

    private void acreditar(Connection con, String numeroCuenta, BigDecimal monto) throws SQLException, ExcepcionInterna {
        try (PreparedStatement ps = con.prepareStatement("UPDATE CUENTA SET SALDO = SALDO + ? WHERE NUMERO_CUENTA = ?")) {
            ps.setBigDecimal(1, monto);
            ps.setString(2, numeroCuenta);
            if (ps.executeUpdate() == 0) {
                throw new ExcepcionInterna("Cuenta destino no válida");
            }
        }
    }

    private double leerSaldo(Connection con, String numeroCuenta) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("SELECT SALDO FROM CUENTA WHERE NUMERO_CUENTA = ?")) {
            ps.setString(1, numeroCuenta);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getBigDecimal(1).doubleValue();
            }
        }
    }

    /**
     * Guarda la fila de la transacción. El número lo genera la base de datos (columna IDENTITY) y se lee con getGeneratedKeys().
     */
    private Transaccion registrar(Connection con, String tipo, BigDecimal monto, String origen, String destino, double saldoResultante) throws SQLException {
        LocalDateTime fecha = LocalDateTime.now();
        try (PreparedStatement ps = con.prepareStatement(
                "INSERT INTO TRANSACCION (TIPO, FECHA_HORA, MONTO, CUENTA_ORIGEN, CUENTA_DESTINO, SALDO_RESULTANTE) VALUES (?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, tipo);
            ps.setTimestamp(2, Timestamp.valueOf(fecha));
            ps.setBigDecimal(3, monto);
            ps.setString(4, origen);
            ps.setString(5, destino);
            ps.setBigDecimal(6, dinero(saldoResultante));
            ps.executeUpdate();
            try (ResultSet claves = ps.getGeneratedKeys()) {
                claves.next();
                return FabricaTransaccion.crear(claves.getInt(1), tipo, fecha, monto.doubleValue(), origen, destino, saldoResultante);
            }
        }
    }

    private Transaccion transaccionDe(ResultSet rs) throws SQLException {
        return FabricaTransaccion.crear(rs.getInt("ID_TRANSACCION"), rs.getString("TIPO"), rs.getTimestamp("FECHA_HORA").toLocalDateTime(),
                rs.getBigDecimal("MONTO").doubleValue(), rs.getString("CUENTA_ORIGEN"), rs.getString("CUENTA_DESTINO"),
                rs.getBigDecimal("SALDO_RESULTANTE").doubleValue());
    }

    private Cliente buscarCliente(Connection con, String cedula) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("SELECT CEDULA, NOMBRE, APELLIDOS, TELEFONO FROM CLIENTE WHERE CEDULA = ?")) {
            ps.setString(1, cedula);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? clienteDe(rs) : null;
            }
        }
    }

    private void insertarCliente(Connection con, Cliente c) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("INSERT INTO CLIENTE (CEDULA, NOMBRE, APELLIDOS, TELEFONO) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, c.getCedula());
            ps.setString(2, c.getNombre());
            ps.setString(3, c.getApellidos());
            ps.setString(4, c.getTelefono());
            ps.executeUpdate();
        }
    }

    private Cliente clienteDe(ResultSet rs) throws SQLException {
        return new Cliente(rs.getString("CEDULA"), rs.getString("NOMBRE"), rs.getString("APELLIDOS"), rs.getString("TELEFONO"));
    }

    /**
     * Convierte un monto double a BigDecimal con dos decimales, que es lo que guarda la base de datos (DECIMAL(15,2)).
     */
    private BigDecimal dinero(double monto) {
        return BigDecimal.valueOf(monto).setScale(2, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ Transacciones SQL

    /**
     * Abre una conexión, ejecuta la operación y hace commit. Si la operación falla hace rollback y deja pasar la excepción.
     */
    private <T> T enTransaccion(Operacion<T> operacion) throws SQLException, ExcepcionInterna {
        try (Connection con = BaseDatos.conectar()) {
            con.setAutoCommit(false);
            try {
                T resultado = operacion.ejecutar(con);
                con.commit();
                return resultado;
            } catch (SQLException | ExcepcionInterna | RuntimeException e) {
                try {
                    con.rollback();
                } catch (SQLException ignorada) {
                    // Si el rollback falla la conexión se cierra de todas formas y la base de datos descarta la transacción
                }
                throw e;
            }
        }
    }

    /**
     * Ejecuta la operación en una transacción. Si la base de datos la cancela por un bloqueo con otro hilo (estado SQL 40xxx) se reintenta.
     * Los errores de SQL se convierten en ExcepcionInterna, con un mensaje corto para el cliente y el error original como causa para el registro del servidor.
     */
    private <T> T ejecutar(Operacion<T> operacion) throws ExcepcionInterna {
        for (int intento = 1; ; intento++) {
            try {
                return enTransaccion(operacion);
            } catch (SQLException e) {
                boolean bloqueo = e.getSQLState() != null && e.getSQLState().startsWith("40");
                if (!bloqueo || intento >= REINTENTOS) {
                    throw errorBD(e);
                }
            }
        }
    }

    private ExcepcionInterna errorBD(SQLException e) {
        if (ESTADO_FUERA_DE_RANGO.equals(e.getSQLState())) {
            return new ExcepcionInterna("El monto o el saldo supera el máximo permitido");
        }
        return new ExcepcionInterna("Error en la base de datos, intente de nuevo", e);
    }
}
