package sosimulator.sec;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;

public final class CryptoService {
    private static final int SALT_LEN = 16, IV_LEN = 12, TAG_BITS = 128, ITERATIONS = 65_536;
    private static final SecureRandom RANDOM = new SecureRandom();

    private CryptoService() {}

    public static byte[] encrypt(byte[] plain, String passphrase) {
        try {
            byte[] salt = random(SALT_LEN), iv = random(IV_LEN);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt), new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain);
            byte[] out = new byte[SALT_LEN + IV_LEN + ct.length];
            System.arraycopy(salt, 0, out, 0, SALT_LEN);
            System.arraycopy(iv, 0, out, SALT_LEN, IV_LEN);
            System.arraycopy(ct, 0, out, SALT_LEN + IV_LEN, ct.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao criptografar", e);
        }
    }

    public static byte[] decrypt(byte[] data, String passphrase) {
        if (data.length < SALT_LEN + IV_LEN + TAG_BITS / 8)
            throw new SecurityException("Dados criptografados inválidos");
        try {
            byte[] salt = Arrays.copyOfRange(data, 0, SALT_LEN);
            byte[] iv = Arrays.copyOfRange(data, SALT_LEN, SALT_LEN + IV_LEN);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt), new GCMParameterSpec(TAG_BITS, iv));
            return c.doFinal(data, SALT_LEN + IV_LEN, data.length - SALT_LEN - IV_LEN);
        } catch (AEADBadTagException e) {
            throw new SecurityException("Chave incorreta ou conteúdo adulterado");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao descriptografar", e);
        }
    }

    public static String hex(byte[] data, int maxBytes) {
        return HexFormat.of().withUpperCase().formatHex(data, 0, Math.min(maxBytes, data.length));
    }

    private static SecretKeySpec deriveKey(String pass, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(pass.toCharArray(), salt, ITERATIONS, 256);
        byte[] k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        return new SecretKeySpec(k, "AES");
    }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }
}
