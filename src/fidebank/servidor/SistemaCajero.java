package fidebank.servidor;

import fidebank.comun.ExcepcionInterna;
import fidebank.comun.Formato;
import fidebank.modelo.Cliente;
import fidebank.modelo.Comprobante;
import fidebank.modelo.Cuenta;
import fidebank.modelo.Transaccion;
import fidebank.servidor.datos.BaseDatos;
import fidebank.servidor.datos.CajeroDAO;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ejecuta las operaciones del cajero (abrir cuenta, ingresar, retirar, depositar, transferir y comprobantes) y valida sus reglas: datos del cliente, PIN de 4 dígitos,
 * montos mayores a cero, cuenta destino válida. Solo la aplicación servidor usa esta clase.
 * Los datos (clientes, cuentas y transacciones) ya no se guardan en un archivo sino en la base de datos, y CajeroDAO es quien las lee y las escribe con SQL.
 * Esta clase ya no necesita métodos sincronizados: la concurrencia entre los hilos del servidor la resuelve la base de datos con transacciones y
 * actualizaciones atómicas del saldo (ver CajeroDAO).
 */
public class SistemaCajero {

    //Largo máximo de los datos del cliente, igual al de las columnas de la tabla CLIENTE
    private static final int MAX_CEDULA = 20;
    private static final int MAX_TELEFONO = 20;
    private static final int MAX_NOMBRE = 60;
    private static final int MAX_APELLIDOS = 80;

    private final CajeroDAO dao = new CajeroDAO();

    //Cantidad de cuentas, se guarda aquí para que la ventana del servidor la muestre cada segundo sin consultar la base de datos
    private final AtomicInteger cuentasRegistradas = new AtomicInteger(0);

    /**
     * Abre la base de datos (la crea con sus tablas si es la primera vez) y lee la cantidad de cuentas que ya hay. Se llama una vez al iniciar el servidor.
     * Si no se puede abrir lanza ExcepcionInterna.
     */
    public void iniciarBaseDatos() throws ExcepcionInterna {
        BaseDatos.inicializar();
        cuentasRegistradas.set(dao.contarCuentas());
    }

    /**
     * Crea una cuenta nueva con saldo de cero. Valida los datos del cliente y que el PIN sea de 4 dígitos, si algo no es válido lanza ExcepcionInterna.
     * Si la cédula ya pertenece a un cliente registrado, la cuenta nueva se asocia a ese cliente en lugar de crear otro.
     */
    public Cuenta abrirCuenta(Cliente cliente, String pin) throws ExcepcionInterna {
        if (cliente == null || !datoValido(cliente.getCedula(), MAX_CEDULA) || !Formato.esNumero(cliente.getCedula())
                || !datoValido(cliente.getTelefono(), MAX_TELEFONO) || !Formato.esNumero(cliente.getTelefono())
                || !datoValido(cliente.getNombre(), MAX_NOMBRE) || !datoValido(cliente.getApellidos(), MAX_APELLIDOS)
                || pin == null || !pin.matches("\\d{4}")) {
            throw new ExcepcionInterna("Revise los datos ingresados");
        }

        Cuenta cuenta = dao.crearCuenta(cliente, pin);
        cuentasRegistradas.incrementAndGet();
        return cuenta;
    }

    /**
     * Busca la cuenta y verifica el PIN. El mensaje es el mismo si falla la cuenta o el PIN, para no dar pistas de cuál de los dos es el incorrecto.
     */
    public Cuenta iniciarSesion(String numeroCuenta, String pin) throws ExcepcionInterna {
        return dao.autenticar(numeroCuenta, pin);
    }

    /**
     * Retira dinero de la cuenta y registra la transacción. Si el monto no es válido o el saldo no alcanza lanza ExcepcionInterna y no se registra nada.
     */
    public Transaccion retirar(Cuenta cuenta, double monto) throws ExcepcionInterna {
        return dao.retirar(cuenta.getNumeroCuenta(), validarMonto(monto));
    }

    /**
     * Deposita dinero en la cuenta y registra la transacción. Si el monto no es válido lanza ExcepcionInterna.
     */
    public Transaccion depositar(Cuenta cuenta, double monto) throws ExcepcionInterna {
        return dao.depositar(cuenta.getNumeroCuenta(), validarMonto(monto));
    }

    /**
     * Revisa que una transferencia se pueda hacer, sin ejecutarla, y devuelve la cuenta destino. Se usa para mostrarle al cliente el titular
     * de la cuenta destino antes de preguntarle si desea continuar. El orden de las validaciones es: cuenta destino, monto y saldo.
     * El saldo definitivo lo vuelve a verificar la base de datos al ejecutar la transferencia, porque entre la validación y la confirmación
     * otro cajero pudo haber retirado dinero.
     */
    public Cuenta validarTransferencia(Cuenta origen, String cuentaDestino, double monto) throws ExcepcionInterna {
        Cuenta destino = dao.buscarCuenta(cuentaDestino);
        if (destino == null || destino.getNumeroCuenta().equals(origen.getNumeroCuenta())) {
            throw new ExcepcionInterna("Cuenta destino no válida");
        }
        double montoValido = validarMonto(monto);
        Cuenta actual = dao.buscarCuenta(origen.getNumeroCuenta());
        if (actual == null || montoValido > actual.getSaldo()) {
            throw new ExcepcionInterna("Saldo insuficiente");
        }
        return destino;
    }

    /**
     * Transfiere dinero de la cuenta de origen a la cuenta destino y registra la transacción. Si alguna validación falla lanza ExcepcionInterna
     * y la transferencia no se realiza ni se registra.
     */
    public Transaccion transferir(Cuenta origen, String cuentaDestino, double monto) throws ExcepcionInterna {
        Cuenta destino = validarTransferencia(origen, cuentaDestino, monto);
        return dao.transferir(origen.getNumeroCuenta(), destino.getNumeroCuenta(), validarMonto(monto));
    }

    /**
     * Busca una transacción por su número, si no existe lanza ExcepcionInterna.
     */
    public Transaccion buscarTransaccion(int idTransaccion) throws ExcepcionInterna {
        return dao.buscarTransaccion(idTransaccion);
    }

    /**
     * Devuelve las transacciones de la cuenta (las que hizo y las transferencias que recibió), la más reciente primero.
     */
    public List<Transaccion> historial(Cuenta cuenta) throws ExcepcionInterna {
        return dao.listarTransacciones(cuenta.getNumeroCuenta());
    }

    /**
     * Arma el comprobante de una transacción con los datos del titular de la cuenta.
     */
    public Comprobante generarComprobante(Transaccion transaccion, Cuenta cuenta) {
        return new Comprobante(transaccion, cuenta.getTitular());
    }

    /**
     * Cantidad de cuentas registradas, la ventana del servidor la usa para mostrar el estado.
     */
    public int cantidadCuentas() {
        return cuentasRegistradas.get();
    }

    /**
     * Revisa que el monto sea mayor a cero y lo devuelve redondeado a dos decimales. Si no es válido lanza ExcepcionInterna.
     */
    private double validarMonto(double monto) throws ExcepcionInterna {
        if (Double.isNaN(monto) || Double.isInfinite(monto) || Formato.redondear(monto) <= 0) {
            throw new ExcepcionInterna("Monto no válido");
        }
        return Formato.redondear(monto);
    }

    /**
     * El texto no puede estar vacío ni ser más largo que la columna de la base de datos donde se guarda.
     */
    private boolean datoValido(String texto, int maximo) {
        return texto != null && !texto.trim().isEmpty() && texto.trim().length() <= maximo;
    }
}
