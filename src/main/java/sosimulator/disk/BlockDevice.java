package sosimulator.disk;

public interface BlockDevice {
    int getBlockSize();
    int getTotalBlocks();
    byte[] read(int blockNo);
    void write(int blockNo, byte[] data);
}
