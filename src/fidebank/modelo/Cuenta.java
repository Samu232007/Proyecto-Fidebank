package fidebank.modelo;

/**
 * Cuenta bancaria de un cliente. Es una "foto" de la fila de la tabla CUENTA en el momento en que se consultó: número de cuenta, titular y saldo.
 * El PIN no forma parte de esta clase porque en la base de datos solo se guarda su hash, y quien lo verifica es el servidor.
 * Los saldos ya no se modifican aquí: los retiros, depósitos y transferencias los hace la base de datos con sentencias UPDATE dentro de una transacción
 * SQL, así dos hilos del servidor nunca pueden pisarse el saldo.
 */
public class Cuenta {

    private final String numeroCuenta;
    private final Cliente titular;
    private final double saldo;

    public Cuenta(String numeroCuenta, Cliente titular, double saldo) {
        this.numeroCuenta = numeroCuenta;
        this.titular = titular;
        this.saldo = saldo;
    }

    public String getNumeroCuenta() {
        return numeroCuenta;
    }

    public Cliente getTitular() {
        return titular;
    }

    public double getSaldo() {
        return saldo;
    }
}
