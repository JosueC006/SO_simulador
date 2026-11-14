package sosimulator.raid;

import sosimulator.disk.*;

public class RaidDevice implements BlockDevice {
    private final RaidLevel level;
    private final Disco[] disks;
    private final boolean[] failed;
    private final int blockSize;
    private final int blocksPerDisk;
    private String lastOperation = "";

    public RaidDevice(RaidLevel level, int numDisks, int blockSize, int blocksPerDisk) {
        if (level == RaidLevel.RAID1 && numDisks < 2)
            throw new IllegalArgumentException("RAID 1 precisa de ao menos 2 discos");
        if ((level == RaidLevel.RAID4 || level == RaidLevel.RAID5) && numDisks < 3)
            throw new IllegalArgumentException(level + " precisa de ao menos 3 discos");
        if (level == RaidLevel.RAID0 && numDisks < 2)
            throw new IllegalArgumentException("RAID 0 precisa de ao menos 2 discos");
        this.level = level;
        this.blockSize = blockSize;
        this.blocksPerDisk = blocksPerDisk;
        this.disks = new Disco[numDisks];
        this.failed = new boolean[numDisks];
        for (int i = 0; i < numDisks; i++) disks[i] = new Disco(blockSize, blocksPerDisk);
    }

    @Override public int getBlockSize() { return blockSize; }

    @Override
    public int getTotalBlocks() {
        return switch (level) {
            case RAID0 -> disks.length * blocksPerDisk;
            case RAID1 -> blocksPerDisk;
            case RAID4, RAID5 -> (disks.length - 1) * blocksPerDisk;
        };
    }

    // ---------- mapeamento lógico -> físico ----------
    /** Para RAID 4/5: stripe = linha; dentro dela há (N-1) blocos de dados e 1 de paridade. */
    private int parityDisk(int stripe) {
        return level == RaidLevel.RAID4 ? disks.length - 1
                : (disks.length - 1) - (stripe % disks.length);
    }

    private int dataDisk(int stripe, int idx) {      // idx = 0..N-2
        int p = parityDisk(stripe);
        return idx < p ? idx : idx + 1;              // pula o disco de paridade
    }

    // ---------- escrita ----------
    @Override
    public void write(int blockNo, byte[] data) {
        byte[] block = pad(data);
        switch (level) {
            case RAID0 -> {
                int d = blockNo % disks.length, row = blockNo / disks.length;
                requireAlive(d);
                disks[d].write(row, block);
                lastOperation = String.format("RAID 0: bloco lógico %d -> Disco %d, bloco %d", blockNo, d + 1, row);
            }
            case RAID1 -> {
                for (int d = 0; d < disks.length; d++)
                    if (!failed[d]) disks[d].write(blockNo, block);
                lastOperation = String.format("RAID 1: bloco lógico %d espelhado em %d discos", blockNo, disks.length);
            }
            case RAID4, RAID5 -> {
                int n = disks.length - 1;
                int stripe = blockNo / n, idx = blockNo % n;
                int d = dataDisk(stripe, idx);
                if (!failed[d]) disks[d].write(stripe, block);
                updateParity(stripe);
                lastOperation = String.format("%s: bloco lógico %d -> Disco %d (bloco %d), paridade no Disco %d",
                        level, blockNo, d + 1, stripe, parityDisk(stripe) + 1);
            }
        }
    }

    /** Recalcula a paridade da linha como XOR dos blocos de dados (ignora disco falho ao ler). */
    private void updateParity(int stripe) {
        int p = parityDisk(stripe);
        if (failed[p]) return;
        byte[] parity = new byte[blockSize];
        for (int d = 0; d < disks.length; d++) {
            if (d == p) continue;
            byte[] b = failed[d] ? reconstructFromOthers(stripe, d) : disks[d].read(stripe);
            xorInto(parity, b);
        }
        disks[p].write(stripe, parity);
    }

    // ---------- leitura ----------
    @Override
    public byte[] read(int blockNo) {
        switch (level) {
            case RAID0 -> {
                int d = blockNo % disks.length;
                requireAlive(d);
                return disks[d].read(blockNo / disks.length);
            }
            case RAID1 -> {
                for (int d = 0; d < disks.length; d++)
                    if (!failed[d]) return disks[d].read(blockNo);
                throw new IllegalStateException("RAID 1: todos os discos falharam");
            }
            default -> {
                int n = disks.length - 1;
                int stripe = blockNo / n, idx = blockNo % n;
                int d = dataDisk(stripe, idx);
                return failed[d] ? reconstructFromOthers(stripe, d) : disks[d].read(stripe);
            }
        }
    }

    /** XOR de todos os outros discos da linha (dados + paridade) reconstrói o bloco perdido. */
    private byte[] reconstructFromOthers(int stripe, int lost) {
        byte[] out = new byte[blockSize];
        for (int d = 0; d < disks.length; d++) {
            if (d == lost) continue;
            if (failed[d]) throw new IllegalStateException("Dois discos falharam: dados irrecuperáveis");
            xorInto(out, disks[d].read(stripe));
        }
        return out;
    }

    // ---------- falhas ----------
    public void failDisk(int diskNumber) {          // 1-based, como no enunciado
        int d = diskNumber - 1;
        if (d < 0 || d >= disks.length) throw new IllegalArgumentException("Disco inválido: " + diskNumber);
        failed[d] = true;
        disks[d] = new Disco(blockSize, blocksPerDisk);   // perde o conteúdo
    }

    public void replaceDisk(int diskNumber) {       // reconstrói o disco substituído
        int d = diskNumber - 1;
        if (!failed[d]) throw new IllegalStateException("Disco " + diskNumber + " não está falho");
        if (level == RaidLevel.RAID0) throw new IllegalStateException("RAID 0 não tem redundância");
        for (int row = 0; row < blocksPerDisk; row++) {
            if (level == RaidLevel.RAID1) {
                for (int o = 0; o < disks.length; o++)
                    if (o != d && !failed[o]) { disks[d].write(row, disks[o].read(row)); break; }
            } else {
                disks[d].write(row, reconstructFromOthers(row, d));
            }
        }
        failed[d] = false;
    }

    // ---------- relatório ----------
    public String lastOperation() { return lastOperation; }

    public String status() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Arranjo Ativo: %s (%d Discos Físicos, Blocos de %d KB)%n",
                level.name().replace("RAID", "RAID "), disks.length, blockSize / 1024));
        for (int d = 0; d < disks.length; d++)
            sb.append(String.format("Disco %d: %s%n", d + 1, failed[d] ? "[FALHO]" : "[OK]"));
        return sb.toString();
    }

    /** Mostra a distribuição de uma linha (stripe) no formato do Exemplo 2.2. */
    public String stripeReport(int stripe) {
        StringBuilder sb = new StringBuilder("[E/S - DISTRIBUIÇÃO EM DISCO]\n");
        if (level == RaidLevel.RAID4 || level == RaidLevel.RAID5) {
            int p = parityDisk(stripe);
            int n = disks.length - 1;
            for (int d = 0; d < disks.length; d++) {
                if (d == p) {
                    sb.append(String.format("Disco %d: [PARIDADE : XOR dos blocos de dados da linha %d]%n", d + 1, stripe));
                } else {
                    int idx = d < p ? d : d - 1;
                    sb.append(String.format("Disco %d: [Bloco lógico %d: Dados - Parte %d (%d KB)]%n",
                            d + 1, stripe * n + idx, idx + 1, blockSize / 1024));
                }
            }
        } else {
            sb.append("(detalhe de paridade disponível apenas em RAID 4/5)\n");
        }
        return sb.toString();
    }

    private void requireAlive(int d) {
        if (failed[d]) throw new IllegalStateException("Disco " + (d + 1) + " falhou (RAID 0 sem redundância)");
    }

    private byte[] pad(byte[] data) {
        byte[] b = new byte[blockSize];
        System.arraycopy(data, 0, b, 0, Math.min(data.length, blockSize));
        return b;
    }

    private static void xorInto(byte[] acc, byte[] other) {
        for (int i = 0; i < acc.length; i++) acc[i] ^= other[i];
    }
}
