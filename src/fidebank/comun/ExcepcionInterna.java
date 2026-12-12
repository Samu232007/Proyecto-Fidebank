package fidebank.comun;

/**
 * Excepción propia del sistema. Se lanza cuando una operación del cajero no se puede realizar: número de cuenta o PIN incorrecto, monto no válido,
 * saldo insuficiente, cuenta destino no válida o un error de la base de datos. El mensaje es el texto que se le muestra al cliente, y la causa (si hay)
 * es el error técnico original, que solo se anota en el registro del servidor.
 */
public class ExcepcionInterna extends Exception {

    //Identificador de versión de la clase (las excepciones son Serializable por defecto)
    private static final long serialVersionUID = 1L;

    public ExcepcionInterna(String mensaje) {
        super(mensaje);
    }

    public ExcepcionInterna(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
