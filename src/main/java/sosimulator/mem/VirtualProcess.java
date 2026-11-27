package sosimulator.mem;

public class VirtualProcess {
    private final int pid;
    private final String name;
    private final long sizeBytes;
    private final PageTableEntry[] table;

    public VirtualProcess(int pid, String name, long sizeBytes, int pages) {
        this.pid = pid;
        this.name = name;
        this.sizeBytes = sizeBytes;
        this.table = new PageTableEntry[pages];
        for (int i = 0; i < pages; i++) table[i] = new PageTableEntry();
    }

    public int pid() { return pid; }
    public String name() { return name; }
    public long sizeBytes() { return sizeBytes; }
    public PageTableEntry[] table() { return table; }
    public int pages() { return table.length; }
}
