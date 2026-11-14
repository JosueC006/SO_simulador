package sosimulator.alloc;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class IndexedAllocation implements AllocationStrategy{
    private static class Slot {
        BlockType type = BlockType.LIVRE;
        Supplier<String> owner;
        int seq;
        int bytesUsed;
    }

    private final Slot[] slots;
    private final int blockSize;

    public IndexedAllocation(int totalBlocks, int blockSize) {
        this.blockSize = blockSize;
        this.slots = new Slot[totalBlocks];
        for (int i = 0; i < totalBlocks; i++) slots[i] = new Slot();
    }

    @Override
    public String name() {
        return "Indexado";
    }

    @Override
    public int allocateRoot(Supplier<String> owner) {
        int b = findFree(1).get(0);
        slots[b].type = BlockType.INODE_RAIZ;
        slots[b].owner = owner;
        return b;
    }

    @Override
    public FileAllocation allocateFile(Supplier<String> owner, long size) {
        int n = (int) Math.ceil((double) size / blockSize);
        List<Integer> free = findFree(1 + n); // verifica tudo antes de alterar

        int inode = free.get(0);
        slots[inode].type = BlockType.INODE_ARQ;
        slots[inode].owner = owner;

        int[] data = new int[n];
        for (int i = 0; i < n; i++) {
            int b = free.get(i + 1);
            data[i] = b;
            Slot s = slots[b];
            s.type = BlockType.DADO;
            s.owner = owner;
            s.seq = i + 1;
            s.bytesUsed = (int) Math.min(blockSize, size - (long) i * blockSize);
        }
        return new FileAllocation(inode, data);
    }

    @Override
    public void freeFile(int inodeBlock, int[] dataBlocks) {
        reset(inodeBlock);
        for (int b : dataBlocks) reset(b);
    }

    @Override
    public List<BlockInfo> blockMap() {
        List<BlockInfo> list = new ArrayList<>();
        for (int i = 0; i < slots.length; i++) {
            Slot s = slots[i];
            String owner = (s.owner == null) ? null : s.owner.get();
            list.add(new BlockInfo(i, s.type, owner, s.seq, s.bytesUsed));
        }
        return list;
    }

    @Override
    public boolean needsCompaction() {
        return false; // alocação indexada não sofre fragmentação externa
    }

    // ---------- auxiliares ----------
    private List<Integer> findFree(int count) {
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < slots.length && free.size() < count; i++) {
            if (slots[i].type == BlockType.LIVRE) free.add(i);
        }
        if (free.size() < count) {
            throw new IllegalStateException("Disco cheio: precisa de " + count + " bloco(s)");
        }
        return free;
    }

    private void reset(int b) {
        slots[b] = new Slot();
    }
}
