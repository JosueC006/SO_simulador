package sosimulator.alloc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class FragmentationReport {
    public record FileInfo(String path, long realSize, long allocated, long internal, int dataBlocks, int lastBlock) {}

    private final List<BlockInfo> map;
    private final int blockSize;
    private final boolean needsCompaction;
    private final String strategyName;

    public FragmentationReport(AllocationStrategy strategy, int blockSize) {
        this.map = strategy.blockMap();
        this.blockSize = blockSize;
        this.needsCompaction = strategy.needsCompaction();
        this.strategyName = strategy.name();
    }

    /** Agrupa os blocos DADO por arquivo. */
    public Map<String, FileInfo> files() {
        Map<String, long[]> acc = new LinkedHashMap<>(); // [bytesUsados, nBlocos, ultimoBloco]
        for (BlockInfo b : map) {
            if (b.type() != BlockType.DADO) continue;
            long[] a = acc.computeIfAbsent(b.owner(), k -> new long[3]);
            a[0] += b.bytesUsed();
            a[1]++;
            a[2] = b.blockNo();
        }
        Map<String, FileInfo> result = new LinkedHashMap<>();
        acc.forEach((path, a) -> {
            long allocated = a[1] * blockSize;
            result.put(path, new FileInfo(path, a[0], allocated, allocated - a[0], (int) a[1], (int) a[2]));
        });
        return result;
    }

    public long totalInternal() {
        return files().values().stream().mapToLong(FileInfo::internal).sum();
    }

    /** Blocos livres fora do maior trecho contíguo livre. */
    public long externalFragmentationBytes() {
        if (!needsCompaction) return 0;
        int free = 0, run = 0, maxRun = 0, runs = 0;
        for (BlockInfo b : map) {
            if (b.type() == BlockType.LIVRE) {
                if (run == 0) runs++;
                run++; free++;
                maxRun = Math.max(maxRun, run);
            } else run = 0;
        }
        return runs > 1 ? (long) (free - maxRun) * blockSize : 0;
    }

    public boolean needsCompaction() { return needsCompaction; }

    public String render() {
        StringBuilder sb = new StringBuilder("--- RELATÓRIO DE FRAGMENTAÇÃO ---\n");
        for (FileInfo f : files().values()) {
            int pct = (int) Math.round(100.0 * f.internal() / blockSize);
            sb.append(String.format("Arquivo '%s'%n", f.path()));
            sb.append(String.format("  Tamanho Real           : %d bytes%n", f.realSize()));
            sb.append(String.format("  Espaço Alocado no Disco: %d bytes (%d blocos de %d bytes)%n",
                    f.allocated(), f.dataBlocks(), blockSize));
            sb.append(String.format("  Fragmentação Interna   : %d bytes (%d%% de desperdício no Bloco %02d)%n",
                    f.internal(), pct, f.lastBlock()));
        }
        sb.append(String.format("Fragmentação Interna Total: %d bytes%n", totalInternal()));
        sb.append(String.format("Fragmentação Externa      : %d bytes%n", externalFragmentationBytes()));
        sb.append(String.format("Necessidade de Compactação: %s%n",
                needsCompaction ? "SIM" : "NÃO (Blocos alocados via " + strategyName.toLowerCase() + ")"));
        return sb.toString();
    }
}
