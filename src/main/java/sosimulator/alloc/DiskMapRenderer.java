package sosimulator.alloc;

import java.util.List;

public class DiskMapRenderer {
    public static String render(AllocationStrategy strategy, int blockSize, int totalBlocks) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Tamanho do Bloco de Disco: %d KB | Total de Blocos: %d (%d KB)%n%n",
                blockSize / 1024, totalBlocks, (long) blockSize * totalBlocks / 1024));
        sb.append(String.format("[MAPA DE ALOCAÇÃO DO DISCO (%s)]%n", strategy.name()));

        List<BlockInfo> map = strategy.blockMap();
        int i = 0;
        while (i < map.size()) {
            BlockInfo b = map.get(i);
            if (b.type() == BlockType.LIVRE) {
                int j = i;
                while (j + 1 < map.size() && map.get(j + 1).type() == BlockType.LIVRE) j++;
                if (j == i) sb.append(String.format("Bloco %02d           : [LIVRE]%n", i));
                else        sb.append(String.format("Bloco %02d..%02d      : [LIVRE]%n", i, j));
                i = j + 1;
                continue;
            }
            switch (b.type()) {
                case INODE_RAIZ -> sb.append(String.format("Bloco %02d [INODE_RAIZ] : Diretório '/'%n", i));
                case INODE_ARQ  -> sb.append(String.format("Bloco %02d [INODE_ARQ]  : Arquivo '%s'%n", i, b.owner()));
                case DADO       -> sb.append(String.format("Bloco %02d [DADO]       : '%s' (Bloco %d - %d bytes ocupados)%n",
                        i, b.owner(), b.seq(), b.bytesUsed()));
                default -> {}
            }
            i++;
        }
        sb.append(System.lineSeparator());
        return sb.toString();
    }
}
