package sosimulator.mem;

import java.util.*;

public class PagedMemory {
    private final int pageSize;                 // em bytes
    private final int totalFrames;
    private final int[] frameOwner;             // PID dono da moldura (-1 = livre)
    private final int[] framePage;              // página lógica carregada na moldura
    private final Deque<Integer> loadOrder = new ArrayDeque<>();  // molduras em ordem de carga (FIFO / Segunda Chance)
    private final Map<Integer, VirtualProcess> processes = new LinkedHashMap<>();
    private ReplacementAlgorithm algorithm = ReplacementAlgorithm.LRU;
    private int nextPid = 100;
    private long clock = 0;                     // relógio lógico: avança a cada acesso
    private long accesses, hits, faults, swapOuts, swapIns;
    public record RefResult(int pid, String name, int page, boolean hit, int frame, boolean swapIn,
                            boolean evicted, int victimPid, String victimName, int victimPage,
                            int victimIdleMs, int timeMs) {}

    private int lastVictimPid, lastVictimPage;
    private String lastVictimName;
    private PageTableEntry lastVictimEntry;

    public PagedMemory(int dynamicKB, int pageSizeKB) {
        this.pageSize = pageSizeKB * 1024;
        this.totalFrames = dynamicKB / pageSizeKB;
        this.frameOwner = new int[totalFrames];
        this.framePage = new int[totalFrames];
        Arrays.fill(frameOwner, -1);
    }

    static String bar(double pct) {
        int n = (int) Math.round(pct / 5.0);
        n = Math.max(0, Math.min(20, n));
        return "[" + "█".repeat(n) + "░".repeat(20 - n) + "]";
    }

    public String internalFragmentationReport() {
        StringBuilder sb = new StringBuilder(String.format("--- FRAGMENTAÇÃO INTERNA (MEMÓRIA VIRTUAL) ---%n"));
        if (processes.isEmpty())
            return sb.append(String.format("Nenhum processo normal ativo.%n")).toString();
        long totalWaste = 0, totalAlloc = 0;
        for (VirtualProcess p : processes.values()) {
            long alloc = (long) p.pages() * pageSize;
            long waste = alloc - p.sizeBytes();
            totalWaste += waste;
            totalAlloc += alloc;
            sb.append(String.format(Locale.US,
                    "%-18s PID %d: %d página(s), %d bytes alocados, desperdício %d bytes (%.1f%%)%n",
                    p.name(), p.pid(), p.pages(), alloc, waste, 100.0 * waste / alloc));
        }
        sb.append(String.format(Locale.US, "Fragmentação Interna Total: %d bytes (%.1f%% do espaço alocado em páginas)%n",
                totalWaste, 100.0 * totalWaste / totalAlloc));
        return sb.toString();
    }

    public int pidOf(String name) {
        VirtualProcess p = find(name);
        return p == null ? -1 : p.pid();
    }

    public String occupancy(boolean frames) {
        int used = usedFrames();
        double pct = 100.0 * used / totalFrames;
        StringBuilder sb = new StringBuilder(String.format("[MEMÓRIA VIRTUAL - REGIÃO DINÂMICA PAGINADA]%n"));
        sb.append(String.format(Locale.US, "Molduras ocupadas : %d de %d (%.1f%%) %s%n",
                used, totalFrames, pct, bar(pct)));
        sb.append(String.format("RAM dinâmica      : %d KB usados de %d KB (páginas de %d KB)%n",
                used * pageSize / 1024, totalFrames * pageSize / 1024, pageSize / 1024));
        sb.append(String.format("Páginas no Swap   : %d | Algoritmo de substituição: %s%n", pagesInSwap(), algorithm.label));

        if (processes.isEmpty()) {
            sb.append(String.format("Nenhum processo normal ativo.%n"));
        } else {
            sb.append(String.format("%-18s %-5s %7s %7s %7s %12s%n", "Processo", "PID", "Páginas", "Na RAM", "Swap", "Não carreg."));
            for (VirtualProcess p : processes.values()) {
                int inRam = 0, swap = 0;
                for (PageTableEntry e : p.table()) { if (e.present()) inRam++; else if (e.inSwap) swap++; }
                sb.append(String.format("%-18s %-5d %7d %7d %7d %12d%n",
                        p.name(), p.pid(), p.pages(), inRam, swap, p.pages() - inRam - swap));
            }
        }
        if (frames) {
            sb.append(String.format("%n--- MAPA DE MOLDURAS ---%n"));
            for (int f = 0; f < totalFrames; f++) {
                if (frameOwner[f] == -1) sb.append(String.format("Moldura %02d : [LIVRE]%n", f));
                else sb.append(String.format("Moldura %02d : %s (PID %d) - Página Lógica %d%n",
                        f, nameOf(f), frameOwner[f], framePage[f]));
            }
        }
        return sb.toString();
    }

    // ---------- criação / encerramento ----------
    public String create(String name, long sizeBytes) {
        if (sizeBytes <= 0) throw new IllegalArgumentException("Tamanho inválido");
        if (find(name) != null) throw new IllegalArgumentException("Já existe processo: " + name);

        int pages = (int) Math.ceil((double) sizeBytes / pageSize);
        VirtualProcess p = new VirtualProcess(nextPid++, name, sizeBytes, pages);
        processes.put(p.pid(), p);

        double kb = sizeBytes / 1024.0, pkb = pageSize / 1024.0;
        long lastUsed = sizeBytes - (long) (pages - 1) * pageSize;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("[CRIAÇÃO DE PROCESSO NÃO CRÍTICO - MEMÓRIA VIRTUAL]%n"));
        sb.append(String.format("PID                 : %d%n", p.pid()));
        sb.append(String.format("Tamanho do Processo : %s KB (%d Bytes)%n", fmt(kb), sizeBytes));
        sb.append(String.format("Tamanho da Página   : %s KB (%d Bytes)%n", fmt(pkb), pageSize));
        sb.append(String.format("Cálculo de Páginas  : %s KB / %s KB = %s -> Requer %d Página%s Lógica%s (%s).%n%n",
                fmt(kb), fmt(pkb), fmt(kb / pkb), pages,
                pages > 1 ? "s" : "", pages > 1 ? "s" : "", pageList(pages)));

        sb.append(String.format("--- ANÁLISE DE FRAGMENTAÇÃO INTERNA ---%n"));
        if (pages <= 8) {
            for (int i = 0; i < pages; i++) sb.append(pageLine(i, i == pages - 1 ? lastUsed : pageSize));
        } else {
            for (int i = 0; i < 3; i++) sb.append(pageLine(i, pageSize));
            sb.append(String.format("... (%d páginas omitidas)%n", pages - 4));
            sb.append(pageLine(pages - 1, lastUsed));
        }
        sb.append(String.format("Fragmentação Interna Total: %d Bytes de desperdício na Página Lógica %d.%n",
                pageSize - lastUsed, pages - 1));
        sb.append(String.format("Status: Tabela de Páginas gerada sem alocar molduras na RAM (Alocação por demanda).%n"));
        return sb.toString();
    }

    public String terminate(String name) {
        VirtualProcess p = find(name);
        if (p == null) throw new IllegalArgumentException("Processo não encontrado: " + name);
        int freed = 0;
        for (int f = 0; f < totalFrames; f++)
            if (frameOwner[f] == p.pid()) {
                frameOwner[f] = -1;
                loadOrder.remove(Integer.valueOf(f));
                freed++;
            }
        long inSwap = Arrays.stream(p.table()).filter(e -> e.inSwap).count();
        processes.remove(p.pid());
        return String.format("[ENCERRAMENTO DE PROCESSO] '%s' (PID %d) finalizado. %d moldura(s) e %d página(s) de swap liberada(s).%n",
                name, p.pid(), freed, inSwap);
    }

    // ---------- tradução (não causa page fault) ----------
    public String translate(String name, int page) {
        VirtualProcess p = require(name, page);
        PageTableEntry e = p.table()[page];
        StringBuilder sb = new StringBuilder("[TRADUÇÃO DE ENDEREÇO: PÁGINA LÓGICA -> MOLDURA FÍSICA]\n");
        if (e.present()) {
            touch(e);
            sb.append(String.format("Solicitação: Página Lógica %d -> Mapeada na Moldura Física %d (RAM Dinâmica) [HIT]%n",
                    page, e.frame));
        } else {
            sb.append(String.format("Solicitação: Página Lógica %d -> NÃO está na RAM [MISS]%s%n", page,
                    e.inSwap ? " (está no Swap)" : ""));
            sb.append(String.format("Um acesso real geraria PAGE FAULT (use execute_step).%n"));
        }
        return sb.toString();
    }

    // ---------- acesso à memória: page fault + substituição ----------
    public String access(String name, int page) {
        VirtualProcess p = require(name, page);
        PageTableEntry e = p.table()[page];
        accesses++;

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("[CPU - REFERÊNCIA DE MEMÓRIA EM EXECUÇÃO]%n"));
        sb.append(String.format("%s requisita acesso à Página Lógica %d...%n", name, page));

        if (e.present()) {
            hits++;
            touch(e);
            sb.append(String.format("- Consulta Tabela de Páginas -> Página Lógica %d na Moldura Física %d [HIT]%n",
                    page, e.frame));
            return sb.toString();
        }

        faults++;
        sb.append(String.format("- Consulta Tabela de Páginas -> Página Lógica %d NÃO ESTÁ NA RAM!%n%n", page));
        sb.append(String.format("[PAGE FAULT DETECTADO]: Página Lógica %d ausente na RAM!%n", page));

        int frame = freeFrame();
        if (frame < 0) {
            sb.append(String.format("Memória RAM cheia. Executando Substituição de Página (Algoritmo %s):%n",
                    algorithm.label));
            frame = evict(sb);
        } else {
            sb.append(String.format("Há moldura livre (Moldura %d): não é necessário substituir.%n", frame));
        }

        if (e.inSwap) {
            e.inSwap = false;
            swapIns++;
            sb.append(String.format("- Trazendo Página Lógica %d do Swap (Disco) para a RAM.%n", page));
        } else {
            sb.append(String.format("- Primeira referência: página criada na RAM por demanda.%n"));
        }

        frameOwner[frame] = p.pid();
        framePage[frame] = page;
        e.frame = frame;
        touch(e);
        loadOrder.addLast(frame);
        sb.append(String.format("- Carregando Página Lógica %d do %s na Moldura Física %d (RAM Dinâmica).%n",
                page, name, frame));
        sb.append(String.format("- Tabela de Páginas atualizada: Página Lógica %d ---> Moldura Física %d.%n", page, frame));
        return sb.toString();
    }

    /** Escolhe a vítima, envia ao swap e devolve a moldura liberada. */
    private int evict(StringBuilder sb) {
        int victim;
        switch (algorithm) {
            case LRU -> {
                victim = -1;
                for (int f = 0; f < totalFrames; f++)
                    if (victim < 0 || entryOf(f).lastAccess < entryOf(victim).lastAccess) victim = f;
                sb.append(String.format("- Analisando histórico de acesso: Página Lógica %d do PID %d (%s) não é usada há %d unidade(s) de tempo (Mais antiga).%n",
                        framePage[victim], frameOwner[victim], nameOf(victim), clock - entryOf(victim).lastAccess));
            }
            case FIFO -> {
                victim = loadOrder.pollFirst();
                sb.append(String.format("- Fila de carga: Página Lógica %d do PID %d (%s) é a mais antiga na RAM (primeira a entrar).%n",
                        framePage[victim], frameOwner[victim], nameOf(victim)));
            }
            default -> {   // SEGUNDA_CHANCE
                int shown = 0, skipped = 0;
                while (true) {
                    int f = loadOrder.pollFirst();
                    PageTableEntry fe = entryOf(f);
                    if (fe.referenced) {
                        fe.referenced = false;
                        loadOrder.addLast(f);
                        if (shown < 3) {
                            sb.append(String.format("- Moldura %d (Página %d, PID %d): bit R=1 -> ganha segunda chance (R=0, vai para o fim da fila).%n",
                                    f, framePage[f], frameOwner[f]));
                            shown++;
                        } else skipped++;
                    } else {
                        if (skipped > 0)
                            sb.append(String.format("- ... mais %d molduras com R=1 receberam segunda chance.%n", skipped));
                        sb.append(String.format("- Moldura %d (Página %d, PID %d): bit R=0 -> selecionada como vítima.%n",
                                f, framePage[f], frameOwner[f]));
                        victim = f;
                        break;
                    }
                }
            }
        }
        loadOrder.remove(Integer.valueOf(victim));

        PageTableEntry ve = entryOf(victim);
        lastVictimPid = frameOwner[victim];
        lastVictimPage = framePage[victim];
        lastVictimName = nameOf(victim);
        lastVictimEntry = ve;
        sb.append(String.format("- Removendo Página Lógica %d do PID %d da RAM -> Salvando no Swap (Disco).%n",
                framePage[victim], frameOwner[victim]));
        ve.frame = -1;
        ve.inSwap = true;
        swapOuts++;
        frameOwner[victim] = -1;
        return victim;
    }

    // ---------- relatórios ----------
    public String pageTable(String name) {
        VirtualProcess p = find(name);
        if (p == null) throw new IllegalArgumentException("Processo não encontrado: " + name);
        StringBuilder sb = new StringBuilder(String.format(
                "--- TABELA DE PÁGINAS: %s (PID %d) ---%n", p.name(), p.pid()));
        for (int i = 0; i < p.pages(); i++) {
            PageTableEntry e = p.table()[i];
            sb.append(String.format("Página %3d -> %s%n", i,
                    e.present() ? "Moldura " + e.frame + " [NA RAM]" : (e.inSwap ? "[NO SWAP]" : "[NÃO CARREGADA]")));
        }
        return sb.toString();
    }

    public String stats() {
        double rate = accesses == 0 ? 0 : 100.0 * faults / accesses;
        return String.format(Locale.US,
                "--- ESTATÍSTICAS DE PAGINAÇÃO ---%n"
                        + "Algoritmo de Substituição : %s%n"
                        + "Acessos                   : %d (hits: %d, page faults: %d)%n"
                        + "Taxa de Page Fault        : %.1f%%%n"
                        + "Páginas enviadas ao Swap  : %d | Trazidas do Swap: %d%n"
                        + "Páginas atualmente no Swap: %d%n",
                algorithm.label, accesses, hits, faults, rate, swapOuts, swapIns, pagesInSwap());
    }

    // ---------- consultas / configuração ----------
    public void setAlgorithm(ReplacementAlgorithm a) { this.algorithm = a; }
    public ReplacementAlgorithm algorithm() { return algorithm; }
    public boolean exists(String name) { return find(name) != null; }
    public int pageSize() { return pageSize; }
    public int totalFrames() { return totalFrames; }
    public int usedFrames() {
        int c = 0;
        for (int o : frameOwner) if (o != -1) c++;
        return c;
    }
    public int pagesInSwap() {
        int c = 0;
        for (VirtualProcess p : processes.values())
            for (PageTableEntry e : p.table()) if (e.inSwap) c++;
        return c;
    }
    public List<VirtualProcess> processes() { return new ArrayList<>(processes.values()); }

    // ---------- auxiliares ----------
    private void touch(PageTableEntry e) { e.lastAccess = ++clock; e.referenced = true; }

    private int freeFrame() {
        for (int f = 0; f < totalFrames; f++) if (frameOwner[f] == -1) return f;
        return -1;
    }

    private PageTableEntry entryOf(int frame) { return processes.get(frameOwner[frame]).table()[framePage[frame]]; }
    private String nameOf(int frame) { return processes.get(frameOwner[frame]).name(); }

    private VirtualProcess require(String name, int page) {
        VirtualProcess p = find(name);
        if (p == null) throw new IllegalArgumentException("Processo não encontrado: " + name);
        if (page < 0 || page >= p.pages())
            throw new IllegalArgumentException("Página inválida: o processo tem " + p.pages()
                    + " páginas (0 a " + (p.pages() - 1) + ")");
        return p;
    }

    private VirtualProcess find(String name) {
        for (VirtualProcess p : processes.values()) if (p.name().equals(name)) return p;
        return null;
    }

    private String pageLine(int i, long used) {
        return String.format("Página Lógica %d : %d Bytes ocupados (%s)%n", i, used,
                used == pageSize ? "100%" : (Math.round(100.0 * used / pageSize) + "% de uso"));
    }

    private static String pageList(int n) {
        if (n == 1) return "Página 0";
        if (n == 2) return "Páginas 0 e 1";
        if (n == 3) return "Páginas 0, 1 e 2";
        return "Páginas 0 a " + (n - 1);
    }

    public int pagesOf(int pid) {
        VirtualProcess p = processes.get(pid);
        return p == null ? 0 : p.pages();
    }

    /** Referência de CPU a uma página (usada pelo motor de processos). Devolve null se o PID/página não existir. */
    public RefResult reference(int pid, int page, int timeMs) {
        VirtualProcess p = processes.get(pid);
        if (p == null || page < 0 || page >= p.pages()) return null;
        PageTableEntry e = p.table()[page];
        accesses++;

        if (e.present()) {
            hits++;
            touch(e);
            e.lastMs = timeMs;
            return new RefResult(pid, p.name(), page, true, e.frame, false, false, -1, null, -1, -1, timeMs);
        }

        faults++;
        boolean evicted = false;
        int vPid = -1, vPage = -1, idle = -1;
        String vName = null;
        int frame = freeFrame();
        if (frame < 0) {
            evicted = true;
            frame = evict(new StringBuilder());          // o texto detalhado da Etapa 4 é descartado aqui
            vPid = lastVictimPid;
            vPage = lastVictimPage;
            vName = lastVictimName;
            idle = lastVictimEntry.lastMs >= 0 ? timeMs - lastVictimEntry.lastMs : -1;
        }

        boolean fromSwap = e.inSwap;
        if (fromSwap) { e.inSwap = false; swapIns++; }
        frameOwner[frame] = pid;
        framePage[frame] = page;
        e.frame = frame;
        touch(e);
        e.lastMs = timeMs;
        loadOrder.addLast(frame);
        return new RefResult(pid, p.name(), page, false, frame, fromSwap, evicted, vPid, vName, vPage, idle, timeMs);
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.format(Locale.US, "%.1f", v);
    }
}
