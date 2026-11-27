package sosimulator.mem;

import java.util.Locale;

public class MemManager {

    private final ReservedRegion reserved;
    private final PagedMemory paged;

    /** Ex.: new MemoryManager(4096, 1024, 128, 4) -> reservada 4 MB (1 MB de núcleo), dinâmica 128 KB com páginas de 4 KB. */
    public MemManager(int reservedTotalKB, int baseKB, int dynamicKB, int pageSizeKB) {
        this.reserved = new ReservedRegion(reservedTotalKB, baseKB);
        this.paged = new PagedMemory(dynamicKB, pageSizeKB);
    }

    public ReservedRegion reserved() { return reserved; }
    public PagedMemory paged() { return paged; }

    private int reportInterval = 0, ops = 0;

    public String reservedOccupancy() {
        int total = reserved.totalKB(), used = reserved.usedKB();
        double pct = 100.0 * used / total;
        return String.format(Locale.US,
                "[ÁREA RESERVADA - ALOCAÇÃO CONTÍGUA]%n"
                        + "Uso               : %d KB de %d KB (%.1f%%) %s%n"
                        + "Livre             : %d KB | Maior bloco contíguo: %d KB%n"
                        + "(o uso inclui o Núcleo Base do SO)%n",
                used, total, pct, PagedMemory.bar(pct), reserved.freeKB(), reserved.largestFreeKB());
    }

    public String virtualOccupancy(boolean frames) { return paged.occupancy(frames); }

    /** Relatório de fragmentação externa (área reservada) e interna (páginas). */
    public String fragmentationReport() {
        StringBuilder sb = new StringBuilder(String.format("--- FRAGMENTAÇÃO EXTERNA (ÁREA RESERVADA) ---%n"));
        sb.append(String.format("Livre: %d KB | Maior bloco contíguo: %d KB%n", reserved.freeKB(), reserved.largestFreeKB()));
        sb.append(reserved.needsCompaction()
                ? String.format("Fragmentação externa: SIM -> compactação recomendada (memory_compact --reserved)%n")
                : String.format("Fragmentação externa: NÃO%n"));
        sb.append(System.lineSeparator()).append(paged.internalFragmentationReport());
        return sb.toString();
    }

    public void setReportInterval(int n) {
        if (n < 0) throw new IllegalArgumentException("Intervalo inválido");
        reportInterval = n;
        ops = 0;
    }

    /** Chamado após cada operação de memória; devolve o relatório quando completa o intervalo. */
    public String tick() {
        if (reportInterval <= 0 || ++ops % reportInterval != 0) return "";
        return String.format("%n=== RELATÓRIO PERIÓDICO DE MEMÓRIA (a cada %d operações) ===%n", reportInterval)
                + fragmentationReport() + System.lineSeparator()
                + reservedOccupancy() + System.lineSeparator()
                + virtualOccupancy(false);
    }

    // área reservada
    public String createCritical(String name, int sizeKB) {
        if (paged.exists(name)) throw new IllegalArgumentException("Já existe processo: " + name);
        return reserved.allocate(name, sizeKB);
    }
    public String reservedReport() { return reserved.report(); }
    public String compactReserved() { return reserved.compact(); }

    // memória virtual
    public String createNormal(String name, long sizeBytes) { return paged.create(name, sizeBytes); }
    public String translate(String name, int page) { return paged.translate(name, page); }
    public String loadPage(String name, int page) { return paged.access(name, page); }
    public String pageTable(String name) { return paged.pageTable(name); }
    public String execute(String name, int page) { return paged.access(name, page); }
    public String pagingStats() { return paged.stats(); }
    public void setAlgorithm(ReplacementAlgorithm a) { paged.setAlgorithm(a); }

    // Encerra o processo, seja crítico ou normal.
    public String terminate(String name) {
        return paged.exists(name) ? paged.terminate(name) : reserved.release(name);
    }
}

