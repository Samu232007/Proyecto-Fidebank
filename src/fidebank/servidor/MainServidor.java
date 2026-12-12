package fidebank.servidor;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import fidebank.comun.ExcepcionInterna;
import fidebank.servidor.vista.VentanaServidor;

/**
 * Desarrollado por Samuel Mora Chaves, para el Proyecto Final de la materia Programación Cliente/Servidor Concurrente, en la Universidad Fidélitas
 *
 * Clase principal de la aplicación SERVIDOR de FideBank (la aplicación del cajero se inicia con Main). Hay que ejecutarla antes de abrir los cajeros.
 *
 * Flujo del servidor:
 * 1. Crea el SistemaCajero y abre la base de datos Derby (carpeta datos/fidebankdb). Si es la primera vez crea las tablas CLIENTE, CUENTA y TRANSACCION,
 *    y si ya existían conserva los datos guardados.
 * 2. Abre la ventana del servidor (VentanaServidor), que inicia el servidor (ServidorCajero) en el puerto definido en Protocolo.
 * 3. El servidor queda en escucha constante: por cada cajero que se conecta crea un hilo (HiloCliente) que atiende su petición, así varios cajeros
 *    pueden operar al mismo tiempo.
 * 4. El servidor es el único que lee y escribe la base de datos, los cajeros solo le envían peticiones por la red (sockets).
 */
public class MainServidor {

    public static void main(String[] args) {

        SistemaCajero sistema = new SistemaCajero();

        // Si la base de datos no se puede abrir (por ejemplo, falta el driver de Derby en la carpeta lib) se avisa y no se inicia el servidor
        try {
            sistema.iniciarBaseDatos();
        } catch (ExcepcionInterna e) {
            JOptionPane.showMessageDialog(null,
                    e.getMessage() + "\nEl servidor no se iniciará.",
                    "Error",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        // Las ventanas de Swing se crean en el hilo de eventos
        SwingUtilities.invokeLater(() -> new VentanaServidor(sistema).setVisible(true));
    }
}
