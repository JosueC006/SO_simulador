package sosimulator.sec;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

public class IntegrityRegistry {
    private final int blockSize;
    private final Map<Integer, String> hashes = new HashMap<>();

    public IntegrityRegistry(int blockSize) { this.blockSize = blockSize; }

    public void record(int blockNo, byte[] data) { hashes.put(blockNo, digest(data)); }
    public void forget(int blockNo) { hashes.remove(blockNo); }
    public boolean isRegistered(int blockNo) { return hashes.containsKey(blockNo); }
    public boolean matches(int blockNo, byte[] current) {
        return digest(current).equals(hashes.get(blockNo));
    }

    /** Completa com zeros até o tamanho do bloco, como o disco faz ao gravar. */
    private String digest(byte[] data) {
        try {
            byte[] block = Arrays.copyOf(data, blockSize);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(block));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
