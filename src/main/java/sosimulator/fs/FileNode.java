package sosimulator.fs;

public class FileNode extends FsNode{
    private long size;
    private int[] blocks = new int[0];   // blocos físicos ocupados
    private boolean encrypted;
    private int storedLength;

    public FileNode(String name, long size) { super(name); this.size = size; }

    public long getSize() { return size; }
    public int[] getBlocks() { return blocks; }
    public void setBlocks(int[] b) { this.blocks = b; }
    public boolean isEncrypted() { return encrypted; }
    public void setEncrypted(boolean e) { this.encrypted = e; }
    public int getStoredLength() { return storedLength; }
    public void setStoredLength(int n) { this.storedLength = n; }
}
