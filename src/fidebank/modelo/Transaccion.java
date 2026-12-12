package fidebank.modelo;

import java.time.LocalDateTime;
import fidebank.comun.Formato;

/**
 * Clase base abstracta de las transacciones del cajero. Retiro, Deposito y Transferencia heredan de esta clase, ya que todas comparten estos datos.
 * Al ser abstracta no se pueden crear objetos Transaccion directamente, y cada subclase da su propia descripción (polimorfismo).
 * Cada transacción se guarda como una fila de la tabla TRANSACCION de la base de datos, y el campo tipo indica de qué subclase es.
 */
public abstract class Transaccion {

    private final int idTransaccion;
    private final String tipo;
    private final LocalDateTime fechaHora;
    private final double monto;
    private final String cuentaOrigen;
    private final String cuentaDestino;
    private final double saldoResultante;

    /**
     * La fecha y hora son las del momento en que se guardó la transacción en la base de datos. La cuenta destino solo se usa en las transferencias, en las demás va null.
     */
    public Transaccion(int idTransaccion, String tipo, LocalDateTime fechaHora, double monto, String cuentaOrigen, String cuentaDestino, double saldoResultante) {
        this.idTransaccion = idTransaccion;
        this.tipo = tipo;
        this.fechaHora = fechaHora;
        this.monto = monto;
        this.cuentaOrigen = cuentaOrigen;
        this.cuentaDestino = cuentaDestino;
        this.saldoResultante = saldoResultante;
    }

    public int getIdTransaccion() {
        return idTransaccion;
    }

    public String getTipo() {
        return tipo;
    }

    public LocalDateTime getFechaHora() {
        return fechaHora;
    }

    public double getMonto() {
        return monto;
    }

    public String getCuentaOrigen() {
        return cuentaOrigen;
    }

    public String getCuentaDestino() {
        return cuentaDestino;
    }

    public double getSaldoResultante() {
        return saldoResultante;
    }

    /**
     * Cada tipo de transacción arma su propio texto con lo que se hizo, por eso es abstracto.
     */
    public abstract String descripcion();

    /**
     * Convierte la transacción en una sola línea de texto para enviarla por la red (historial de transacciones). Los campos van separados por punto y coma:
     * número;tipo;fecha y hora;monto;cuenta origen;cuenta destino (o - si no tiene);saldo resultante. FabricaTransaccion.desdeLinea hace el camino inverso.
     */
    public String aLinea() {
        return idTransaccion + ";" + tipo + ";" + fechaHora + ";" + monto + ";" + cuentaOrigen + ";" + (cuentaDestino == null ? "-" : cuentaDestino) + ";" + saldoResultante;
    }

    @Override
    public String toString() {
        return "#" + idTransaccion + " " + Formato.formatearFecha(fechaHora) + " - " + descripcion();
    }
}
