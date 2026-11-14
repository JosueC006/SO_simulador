package sosimulator.disk;

public class Disco implements BlockDevice{
    private final int blockSize;
    private final int totalBlocks;
    private final byte[][] blocks;

    public Disco(int blockSize, int totalBlocks) {
        this.blockSize = blockSize;
        this.totalBlocks = totalBlocks;
        this.blocks = new byte[totalBlocks][blockSize];
    }

    @Override
    public int getBlockSize()   { return blockSize; }

    @Override
    public int getTotalBlocks() { return totalBlocks; }

    @Override
    public byte[] read(int blockNo) {
        checkRange(blockNo);
        return blocks[blockNo].clone();
    }

    @Override
    public void write(int blockNo, byte[] data) {
        checkRange(blockNo);
        if (data.length > blockSize)
            throw new IllegalArgumentException("Dados maiores que o bloco");
        blocks[blockNo] = new byte[blockSize];
        System.arraycopy(data, 0, blocks[blockNo], 0, data.length);
    }

    private void checkRange(int blockNo) {
        if (blockNo < 0 || blockNo >= totalBlocks)
            throw new IndexOutOfBoundsException("Bloco inválido: " + blockNo);
    }
}
