package fidebank.modelo;

import java.time.LocalDateTime;

/**
 * Crea el objeto de la subclase de Transaccion que corresponde a un tipo guardado como texto (Retiro, Depósito o Transferencia).
 * La usan el servidor, al leer la tabla TRANSACCION de la base de datos, y el cajero, al leer el historial que le envía el servidor.
 */
public class FabricaTransaccion {

    /**
     * Crea la transacción según su tipo. La cuenta destino solo se usa en las transferencias, en las demás se ignora.
     */
    public static Transaccion crear(int id, String tipo, LocalDateTime fecha, double monto, String origen, String destino, double saldo) {
        return switch (tipo) {
            case Retiro.TIPO -> new Retiro(id, fecha, monto, origen, saldo);
            case Deposito.TIPO -> new Deposito(id, fecha, monto, origen, saldo);
            case Transferencia.TIPO -> new Transferencia(id, fecha, monto, origen, destino, saldo);
            default -> throw new IllegalArgumentException("Tipo de transacción desconocido: " + tipo);
        };
    }

    /**
     * Convierte una línea creada con Transaccion.aLinea() otra vez en una transacción. Si la línea no tiene el formato esperado lanza IllegalArgumentException.
     */
    public static Transaccion desdeLinea(String linea) {
        String[] c = linea.split(";", -1);
        if (c.length != 7) {
            throw new IllegalArgumentException("Línea de transacción incompleta: " + linea);
        }
        try {
            String destino = c[5].equals("-") ? null : c[5];
            return crear(Integer.parseInt(c[0]), c[1], LocalDateTime.parse(c[2]), Double.parseDouble(c[3]), c[4], destino, Double.parseDouble(c[6]));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Línea de transacción no válida: " + linea, e);
        }
    }
}
