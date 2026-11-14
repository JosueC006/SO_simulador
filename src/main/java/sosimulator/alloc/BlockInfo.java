package sosimulator.alloc;

public record BlockInfo(int blockNo, BlockType type, String owner, int seq, int bytesUsed) {}
