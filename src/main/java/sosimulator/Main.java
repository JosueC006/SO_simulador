package sosimulator;

import sosimulator.alloc.IndexedAllocation;
import sosimulator.disk.Disco;
import sosimulator.fs.FileSystem;

public class Main {
    public static void main(String[] args) {
        Disco disco = new Disco(4096, 16);
        FileSystem fs = new FileSystem(disco,
                new IndexedAllocation(disco.getTotalBlocks(), disco.getBlockSize()));
        new Shell(fs).run();
    }
}
