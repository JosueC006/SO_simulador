package sosimulator;

import sosimulator.alloc.IndexedAllocation;
import sosimulator.disk.Disco;
import sosimulator.fs.FileSystem;
import sosimulator.io.IoDevice;
import sosimulator.raid.*;

public class Main {
    public static void main(String[] args) {
        RaidDevice raid = new RaidDevice(RaidLevel.RAID5, 3, 4096, 16);
        Disco disco = new Disco(4096, 16);
        IoDevice io = new IoDevice(disco, 199, 53);   // 200 trilhas, cabeça na trilha 53
        FileSystem fs = new FileSystem(io,
                new IndexedAllocation(disco.getTotalBlocks(), disco.getBlockSize()));
        new Shell(fs, io, raid).run();
    }
}
