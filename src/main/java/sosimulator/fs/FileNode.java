package sosimulator.fs;

public class FileNode extends FsNode{
    private long size;
    private int[] blocks = new int[0];   // blocos físicos ocupados

    public FileNode(String name, long size) { super(name); this.size = size; }

    public long getSize() { return size; }
    public int[] getBlocks() { return blocks; }
    public void setBlocks(int[] b) { this.blocks = b; }
}
