package fidebank.servidor.datos;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Protege los PIN antes de guardarlos en la base de datos. El PIN nunca se guarda tal cual: se guarda un hash PBKDF2 (con HMAC-SHA256) junto con una
 * "sal" aleatoria distinta para cada cuenta, así dos cuentas con el mismo PIN no tienen el mismo hash y no se puede leer el PIN desde la base de datos.
 * Usa solo las clases de seguridad que trae Java (sin librerías externas).
 */
public class Seguridad {

    private static final int ITERACIONES = 10_000;
    private static final int BITS_HASH = 256;
    private static final SecureRandom ALEATORIO = new SecureRandom();

    /**
     * Genera una sal nueva y calcula el hash del PIN. Devuelve un arreglo con la sal y el hash, ambos en hexadecimal, listos para guardarse.
     */
    public static String[] protegerPin(String pin) {
        byte[] sal = new byte[16];
        ALEATORIO.nextBytes(sal);
        return new String[]{HexFormat.of().formatHex(sal), HexFormat.of().formatHex(calcular(pin, sal))};
    }

    /**
     * Calcula el hash del PIN recibido con la sal guardada y lo compara con el hash guardado.
     */
    public static boolean verificarPin(String pin, String salHex, String hashHex) {
        byte[] calculado = calcular(pin, HexFormat.of().parseHex(salHex));
        return MessageDigest.isEqual(calculado, HexFormat.of().parseHex(hashHex));
    }

    private static byte[] calcular(String pin, byte[] sal) {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), sal, ITERACIONES, BITS_HASH);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo calcular el hash del PIN", e);
        } finally {
            spec.clearPassword();
        }
    }
}
