package fidebank.modelo;

import fidebank.comun.Formato;
import java.time.LocalDateTime;

/**
 * Transacción de transferencia entre cuentas. Es la única que usa la cuenta destino, y el saldo resultante es el de la cuenta de origen.
 */
public class Transferencia extends Transaccion {

    //Texto que se guarda en la columna TIPO de la tabla TRANSACCION
    public static final String TIPO = "Transferencia";

    public Transferencia(int idTransaccion, LocalDateTime fechaHora, double monto, String cuentaOrigen, String cuentaDestino, double saldoResultante) {
        super(idTransaccion, TIPO, fechaHora, monto, cuentaOrigen, cuentaDestino, saldoResultante);
    }

    @Override
    public String descripcion() {
        return "Transferencia de " + Formato.formatearMonto(getMonto()) + " de la cuenta " + getCuentaOrigen() + " a la cuenta " + getCuentaDestino();
    }
}
