package fidebank.modelo;

import fidebank.comun.Formato;
import java.time.LocalDateTime;

/**
 * Transacción de depósito de dinero. Hereda los datos comunes de Transaccion y no usa cuenta destino.
 */
public class Deposito extends Transaccion {

    //Texto que se guarda en la columna TIPO de la tabla TRANSACCION
    public static final String TIPO = "Depósito";

    public Deposito(int idTransaccion, LocalDateTime fechaHora, double monto, String cuentaOrigen, double saldoResultante) {
        super(idTransaccion, TIPO, fechaHora, monto, cuentaOrigen, null, saldoResultante);
    }

    @Override
    public String descripcion() {
        return "Depósito de " + Formato.formatearMonto(getMonto()) + " en la cuenta " + getCuentaOrigen();
    }
}
