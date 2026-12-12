package fidebank.servidor.datos;

import fidebank.comun.ExcepcionInterna;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Conexión con la base de datos de FideBank. Usa Java DB (Apache Derby) en modo servidor: el programa se conecta con el driver de red (derbyclient.jar)
 * al servidor de Java DB, que en NetBeans se inicia desde Services > Databases > Java DB > clic derecho > Start Server.
 * Solo la aplicación servidor de FideBank usa esta clase (los cajeros nunca tocan la base de datos, solo hablan con el servidor por sockets).

 * Tablas:
 *   CLIENTE      (cedula, nombre, apellidos, telefono)
 *   CUENTA       (numero_cuenta, cedula -> CLIENTE, pin_salt, pin_hash, saldo)
 *   TRANSACCION  (id_transaccion, tipo, fecha_hora, monto, cuenta_origen -> CUENTA, cuenta_destino -> CUENTA, saldo_resultante)
 */
public class BaseDatos {

    //Dirección de la base de datos en el servidor de Java DB (puerto 1527 por defecto) y usuario y clave con los que se entra
    private static final String URL = "jdbc:derby://localhost:1527/FideBankDB;create=true";
    private static final String USUARIO = "app";
    private static final String CLAVE = "app";

    //true solo si se usa Derby embebido, ya que ese modo se debe apagar al cerrar el programa (el modo servidor no)
    private static final boolean EMBEBIDO = false;

    //Código de error de Derby cuando se intenta crear una tabla que ya existe
    private static final String TABLA_YA_EXISTE = "X0Y32";

    /**
     * Abre una conexión nueva. Cada operación usa su propia conexión (así los hilos del servidor no comparten una), y la cierra al terminar.
     * Si no se puede conectar, el mensaje explica la causa más común (servidor de Java DB apagado o driver faltante).
     */
    public static Connection conectar() throws SQLException {
        try {
            return DriverManager.getConnection(URL, USUARIO, CLAVE);
        } catch (SQLException e) {
            String detalle = String.valueOf(e.getMessage());
            if (detalle.contains("No suitable driver")) {
                throw new SQLException("No se encontró el driver de la base de datos. Agregue derbyclient.jar y derbyshared.jar a las librerías del proyecto (carpeta lib).", e);
            }
            if (detalle.contains("Error connecting to server") || detalle.contains("Connection refused")) {
                throw new SQLException("No se pudo conectar con Java DB. Inicie el servidor en NetBeans: Services > Databases > Java DB > clic derecho > Start Server.", e);
            }
            throw e;
        }
    }

    /**
     * Crea la base de datos y las tablas si todavía no existen. Se llama una vez al iniciar el servidor.
     * Si las tablas ya existen (porque el servidor ya se había ejecutado antes) no se toca nada, así los datos guardados se conservan.
     */
    public static void inicializar() throws ExcepcionInterna {
        try (Connection con = conectar(); Statement st = con.createStatement()) {
            crearTabla(st, """
                    CREATE TABLE CLIENTE (
                        CEDULA VARCHAR(20) NOT NULL PRIMARY KEY,
                        NOMBRE VARCHAR(60) NOT NULL,
                        APELLIDOS VARCHAR(80) NOT NULL,
                        TELEFONO VARCHAR(20) NOT NULL
                    )""");
            crearTabla(st, """
                    CREATE TABLE CUENTA (
                        NUMERO_CUENTA VARCHAR(4) NOT NULL PRIMARY KEY,
                        CEDULA VARCHAR(20) NOT NULL REFERENCES CLIENTE (CEDULA),
                        PIN_SALT VARCHAR(32) NOT NULL,
                        PIN_HASH VARCHAR(64) NOT NULL,
                        SALDO DECIMAL(15,2) NOT NULL DEFAULT 0 CHECK (SALDO >= 0)
                    )""");
            crearTabla(st, """
                    CREATE TABLE TRANSACCION (
                        ID_TRANSACCION INTEGER NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                        TIPO VARCHAR(20) NOT NULL,
                        FECHA_HORA TIMESTAMP NOT NULL,
                        MONTO DECIMAL(15,2) NOT NULL CHECK (MONTO > 0),
                        CUENTA_ORIGEN VARCHAR(4) NOT NULL REFERENCES CUENTA (NUMERO_CUENTA),
                        CUENTA_DESTINO VARCHAR(4) REFERENCES CUENTA (NUMERO_CUENTA),
                        SALDO_RESULTANTE DECIMAL(15,2) NOT NULL
                    )""");
        } catch (SQLException e) {
            throw new ExcepcionInterna("No se pudo abrir la base de datos: " + e.getMessage(), e);
        }
    }

    /**
     * Cierra la base de datos al cerrar el servidor. En modo servidor no hay nada que cerrar, el servidor de Java DB sigue encendido con sus datos.
     * Solo el modo embebido necesita apagarse; Derby avisa que se cerró lanzando una SQLException con el estado 08006, es lo esperado.
     */
    public static void cerrar() {
        if (!EMBEBIDO) {
            return;
        }
        try {
            DriverManager.getConnection("jdbc:derby:;shutdown=true");
        } catch (SQLException e) {
            // Derby siempre lanza esta excepción al apagarse, no es un error
        }
    }

    private static void crearTabla(Statement st, String sql) throws SQLException {
        try {
            st.executeUpdate(sql);
        } catch (SQLException e) {
            if (!TABLA_YA_EXISTE.equals(e.getSQLState())) {
                throw e;
            }
        }
    }
}
