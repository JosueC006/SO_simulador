package sosimulator.alloc;

import java.util.List;
import java.util.function.Supplier;

public interface AllocationStrategy {
    String name();
    int allocateRoot(Supplier<String> owner);
    FileAllocation allocateFile(Supplier<String> owner, long size);
    void freeFile(int inodeBlock, int[] dataBlocks);
    List<BlockInfo> blockMap();
    boolean needsCompaction();
}
