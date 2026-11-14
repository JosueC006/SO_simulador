package sosimulator.io;

import sosimulator.disk.BlockDevice;

import java.util.ArrayList;
import java.util.List;

public class IoDevice implements BlockDevice {
    private final BlockDevice inner;
    private final int maxTrack;
    private final List<Integer> queue = new ArrayList<>();
    private int head;
    private DiskScheduler scheduler = new SstfScheduler();

    public IoDevice(BlockDevice inner, int maxTrack, int initialHead) {
        this.inner = inner;
        this.maxTrack = maxTrack;
        this.head = initialHead;
    }

    @Override public int getBlockSize()   { return inner.getBlockSize(); }
    @Override public int getTotalBlocks() { return inner.getTotalBlocks(); }

    @Override
    public byte[] read(int blockNo) {
        queue.add(trackOf(blockNo));
        return inner.read(blockNo);
    }

    @Override
    public void write(int blockNo, byte[] data) {
        queue.add(trackOf(blockNo));
        inner.write(blockNo, data);
    }

    /** Distribui os blocos pelas trilhas: com 16 blocos e 200 trilhas, bloco 2 -> trilha 25. */
    public int trackOf(int blockNo) {
        return (int) ((long) blockNo * (maxTrack + 1) / inner.getTotalBlocks());
    }

    /** Injeta uma requisição direta numa trilha (útil para demonstrar o Exemplo 2.1). */
    public void enqueueTrack(int track) {
        if (track < 0 || track > maxTrack)
            throw new IllegalArgumentException("Trilha inválida (0 a " + maxTrack + "): " + track);
        queue.add(track);
    }

    public void setHead(int track) {
        if (track < 0 || track > maxTrack)
            throw new IllegalArgumentException("Trilha inválida (0 a " + maxTrack + "): " + track);
        head = track;
    }

    public void setScheduler(DiskScheduler s) { this.scheduler = s; }
    public int getHead() { return head; }

    public String pendingReport() {
        return String.format("[E/S] Requisições de leitura/escrita pendentes nas trilhas: %s%n"
                + "Posição atual da cabeça de leitura: Trilha %d%n", queue, head);
    }

    /** Atende a fila inteira com o algoritmo escolhido e move a cabeça. */
    public String flush() {
        if (queue.isEmpty()) return "Nenhuma requisição pendente.\n";
        String report = pendingReport() + System.lineSeparator();
        ScheduleResult r = scheduler.schedule(head, new ArrayList<>(queue), maxTrack);
        head = r.path().get(r.path().size() - 1);
        queue.clear();
        return report + r.render();
    }

    /** Simula um ataque: grava direto no dispositivo interno, sem fila de E/S e sem registro de integridade. */
    public void rawWrite(int blockNo, byte[] data) {
        inner.write(blockNo, data);
    }
}
