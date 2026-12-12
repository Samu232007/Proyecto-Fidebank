package fidebank.modelo;

import fidebank.comun.Formato;
import java.time.LocalDateTime;

/**
 * Transacción de retiro de fondos. Hereda los datos comunes de Transaccion y no usa cuenta destino.
 */
public class Retiro extends Transaccion {

    //Texto que se guarda en la columna TIPO de la tabla TRANSACCION
    public static final String TIPO = "Retiro";

    public Retiro(int idTransaccion, LocalDateTime fechaHora, double monto, String cuentaOrigen, double saldoResultante) {
        super(idTransaccion, TIPO, fechaHora, monto, cuentaOrigen, null, saldoResultante);
    }

    @Override
    public String descripcion() {
        return "Retiro de " + Formato.formatearMonto(getMonto()) + " de la cuenta " + getCuentaOrigen();
    }
}
