package sosimulator.mem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ReservedRegion {

    private static class Segment {
        int start;          // KB
        int size;           // KB
        String owner;       // null = livre
        final boolean fixed; // núcleo base: não pode ser encerrado

        Segment(int start, int size, String owner, boolean fixed) {
            this.start = start; this.size = size; this.owner = owner; this.fixed = fixed;
        }
        int end() { return start + size; }
        boolean isFree() { return owner == null; }
    }

    private final int totalKB;
    private final List<Segment> segments = new ArrayList<>();

    public ReservedRegion(int totalKB, int baseKB) {
        this.totalKB = totalKB;
        segments.add(new Segment(0, baseKB, "Núcleo Base do SO", true));
        segments.add(new Segment(baseKB, totalKB - baseKB, null, false));
    }

    // ---------- alocação ----------
    public String allocate(String name, int sizeKB) {
        if (sizeKB <= 0) throw new IllegalArgumentException("Tamanho inválido");
        if (find(name) != null) throw new IllegalArgumentException("Já existe processo crítico: " + name);

        Segment hole = null;
        for (Segment s : segments)
            if (s.isFree() && s.size >= sizeKB) { hole = s; break; }

        if (hole == null) {
            if (freeKB() >= sizeKB)
                throw new IllegalStateException(String.format(
                        "Fragmentação externa: há %d KB livres, mas o maior bloco contíguo tem %d KB. "
                                + "Execute 'memory_compact --reserved'.", freeKB(), largestFreeKB()));
            throw new IllegalStateException(String.format(
                    "Área reservada cheia: pedido de %d KB, livre %d KB.", sizeKB, freeKB()));
        }

        int idx = segments.indexOf(hole);
        Segment seg = new Segment(hole.start, sizeKB, name, false);
        segments.add(idx, seg);
        hole.start += sizeKB;
        hole.size -= sizeKB;
        if (hole.size == 0) segments.remove(hole);

        return String.format(Locale.US,
                "- Alocado de forma contígua na Área Reservada: [%s até %s] (%d KB)",
                mb(seg.start), mb(seg.end()), sizeKB);
    }

    public String release(String name) {
        Segment s = find(name);
        if (s == null) throw new IllegalArgumentException("Processo crítico não encontrado: " + name);
        if (s.fixed) throw new IllegalArgumentException("O núcleo base do SO não pode ser encerrado");

        int start = s.start, end = s.end(), size = s.size;
        s.owner = null;
        mergeFree();
        return String.format(Locale.US,
                "[ENCERRAMENTO DE PROCESSO CRÍTICO] Processo '%s' finalizado.%n"
                        + "Área de %d KB no intervalo [%s a %s] liberada na Área Reservada da RAM.%n",
                name, size, mb(start), mb(end));
    }

    // ---------- compactação ----------
    public String compact() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("[EXECUTANDO COMPACTAÇÃO DA ÁREA RESERVADA DA RAM]%n"));
        sb.append(String.format("Realocando blocos contíguos para eliminar a fragmentação externa...%n"));

        List<Segment> result = new ArrayList<>();
        int cursor = 0, moved = 0;
        for (Segment s : segments) {
            if (s.isFree()) continue;
            if (s.start != cursor) {
                int oldStart = s.start, oldEnd = s.end();
                s.start = cursor;
                moved++;
                sb.append(String.format(Locale.US,
                        "- Mapeamento de '%s': [%s a %s] -> Ajustado para: [%s a %s]%n",
                        s.owner, mb(oldStart), mb(oldEnd), mb(s.start), mb(s.end())));
            }
            cursor += s.size;
            result.add(s);
        }
        if (cursor < totalKB) result.add(new Segment(cursor, totalKB - cursor, null, false));
        segments.clear();
        segments.addAll(result);

        if (moved == 0) sb.append(String.format("- Nenhuma realocação necessária.%n"));
        sb.append(String.format("%n--- MAPA APÓS COMPACTAÇÃO ---%n"));
        sb.append(renderSegments());
        sb.append(String.format("Resultado: Fragmentação externa eliminada. Maior bloco contíguo: %d KB.%n",
                largestFreeKB()));
        return sb.toString();
    }

    // ---------- relatórios ----------
    public String report() {
        return String.format("--- MAPA DA ÁREA CRÍTICA/RESERVADA DA RAM (Total: %d MB - Alocação Fixa) ---%n",
                totalKB / 1024)
                + renderSegments() + System.lineSeparator() + diagnosis();
    }

    private String renderSegments() {
        StringBuilder sb = new StringBuilder();
        boolean single = freeSegments() <= 1;
        int n = 0;
        for (Segment s : segments) {
            String range = String.format(Locale.US, "[%s - %s]", mb(s.start), mb(s.end()));
            if (s.isFree()) {
                if (single)
                    sb.append(String.format("%s : %-21s (%d KB) [LIVRE]%n", range, "Bloco Livre Contíguo", s.size));
                else
                    sb.append(String.format("%s : %-21s (%d KB) [LIVRE - LACUNA]%n",
                            range, "FRAGMENTO LIVRE " + (++n), s.size));
            } else {
                sb.append(String.format("%s : %-21s (%d KB) [OCUPADO]%n", range, s.owner, s.size));
            }
        }
        return sb.toString();
    }

    private String diagnosis() {
        int free = freeKB(), largest = largestFreeKB(), frags = freeSegments();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("--- DIAGNÓSTICO DE FRAGMENTAÇÃO EXTERNA ---%n"));
        sb.append(String.format("Total de Memória Livre na Área Reservada : %d KB (%s)%n", free, mb(free)));
        sb.append(String.format("Maior Bloco Contíguo Disponível          : %d KB (%s)%n", largest, mb(largest)));
        if (frags > 1) {
            int example = largest + (free - largest) / 2;   // pedido que cabe no total, mas não num bloco só
            sb.append(String.format("Fragmentação Externa Detectada           : SIM (%d fragmentos não contíguos)%n", frags));
            sb.append(String.format("Status: Uma requisição contígua de %d KB falhará por ausência de bloco único.%n", example));
        } else {
            sb.append(String.format("Fragmentação Externa Detectada           : NÃO%n"));
            sb.append(String.format("Status: Qualquer requisição contígua de até %d KB pode ser atendida.%n", largest));
        }
        return sb.toString();
    }

    // ---------- consultas ----------
    public boolean needsCompaction() { return freeSegments() > 1; }
    public int freeKB() { return segments.stream().filter(Segment::isFree).mapToInt(s -> s.size).sum(); }
    public int usedKB() { return totalKB - freeKB(); }
    public int totalKB() { return totalKB; }
    public int largestFreeKB() { return segments.stream().filter(Segment::isFree).mapToInt(s -> s.size).max().orElse(0); }

    // ---------- auxiliares ----------
    private int freeSegments() { return (int) segments.stream().filter(Segment::isFree).count(); }

    private Segment find(String name) {
        for (Segment s : segments) if (name.equals(s.owner)) return s;
        return null;
    }

    private void mergeFree() {
        int i = 0;
        while (i < segments.size() - 1) {
            Segment a = segments.get(i), b = segments.get(i + 1);
            if (a.isFree() && b.isFree()) { a.size += b.size; segments.remove(i + 1); }
            else i++;
        }
    }

    private static String mb(int kb) { return String.format(Locale.US, "%.1f MB", kb / 1024.0); }
}
