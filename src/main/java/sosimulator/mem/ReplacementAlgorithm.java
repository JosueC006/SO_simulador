package sosimulator.mem;

public enum ReplacementAlgorithm {
    LRU("LRU"), SEGUNDA_CHANCE("Segunda Chance"), FIFO("FIFO");

    public final String label;
    ReplacementAlgorithm(String label) { this.label = label; }
}
