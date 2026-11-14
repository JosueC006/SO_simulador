package sosimulator.fs;

import sosimulator.alloc.*;
import sosimulator.disk.BlockDevice;

import java.nio.charset.StandardCharsets;

public class FileSystem {
    private final BlockDevice disk;
    private final AllocationStrategy strategy;
    private final DirectoryNode root = new DirectoryNode("");
    private final PathResolver resolver = new PathResolver(root);
    private DirectoryNode cwd = root;

    public FileSystem(BlockDevice disk, AllocationStrategy strategy) {
        this.disk = disk;
        this.strategy = strategy;
        root.setMetaBlock(strategy.allocateRoot(root::getPath));
    }

    // ---------- CREATE ----------
    public void mkdir(String path) {
        DirectoryNode parent = resolver.findParent(path, cwd);
        if (parent == null) throw new IllegalArgumentException("Caminho inválido: " + path);
        String name = resolver.baseName(path, cwd);
        if (parent.get(name) != null) throw new IllegalArgumentException("Já existe: " + path);
        parent.add(new DirectoryNode(name));
    }

    public void create(String path, long size) {
        DirectoryNode parent = resolver.findParent(path, cwd);
        if (parent == null) throw new IllegalArgumentException("Caminho inválido: " + path);
        String name = resolver.baseName(path, cwd);
        if (parent.get(name) != null) throw new IllegalArgumentException("Já existe: " + path);

        FileNode file = new FileNode(name, size);
        FileAllocation alloc = strategy.allocateFile(file::getPath, size); // pode lançar erro de disco cheio
        file.setMetaBlock(alloc.inodeBlock());
        file.setBlocks(alloc.dataBlocks());
        parent.add(file);
    }

    // ---------- UPDATE ----------
    public void write(String path, String text) {
        FileNode file = getFile(path);
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int bs = disk.getBlockSize();
        if (data.length > (long) file.getBlocks().length * bs)
            throw new IllegalArgumentException("Conteúdo maior que o espaço alocado");

        for (int i = 0; i < file.getBlocks().length; i++) {
            int from = i * bs;
            if (from >= data.length) break;
            int to = Math.min(from + bs, data.length);
            byte[] chunk = new byte[to - from];
            System.arraycopy(data, from, chunk, 0, chunk.length);
            disk.write(file.getBlocks()[i], chunk);
        }
    }

    public void move(String oldPath, String newPath) {
        FsNode node = resolver.find(oldPath, cwd);
        if (node == null || node.getParent() == null)
            throw new IllegalArgumentException("Origem inválida: " + oldPath);
        DirectoryNode newParent = resolver.findParent(newPath, cwd);
        String newName = resolver.baseName(newPath, cwd);
        if (newParent == null || newParent.get(newName) != null)
            throw new IllegalArgumentException("Destino inválido: " + newPath);

        for (DirectoryNode p = newParent; p != null; p = p.getParent())
            if (p == node) throw new IllegalArgumentException("Não é possível mover um diretório para dentro dele mesmo");

        node.getParent().remove(node.getName());
        node.setName(newName);
        newParent.add(node);
    }

    // ---------- READ ----------
    public String read(String path) {
        FileNode file = getFile(path);
        byte[] out = new byte[(int) file.getSize()];
        int bs = disk.getBlockSize();
        for (int i = 0; i < file.getBlocks().length; i++) {
            byte[] block = disk.read(file.getBlocks()[i]);
            int from = i * bs;
            int len = Math.min(bs, out.length - from);
            System.arraycopy(block, 0, out, from, len);
        }
        return new String(out, StandardCharsets.UTF_8).replace("\0", "");
    }

    public String ls(String path) {
        FsNode node = resolver.find(path, cwd);
        if (!(node instanceof DirectoryNode dir))
            throw new IllegalArgumentException("Não é diretório: " + path);
        StringBuilder sb = new StringBuilder();
        for (FsNode c : dir.getChildren().values())
            sb.append(c instanceof DirectoryNode ? "[DIR] " : "[ARQ] ").append(c.getName()).append("\n");
        return sb.toString();
    }

    // ---------- DELETE ----------
    public void rm(String path) {
        FileNode file = getFile(path);
        strategy.freeFile(file.getMetaBlock(), file.getBlocks());
        file.getParent().remove(file.getName());
    }

    public void rmdir(String path) {
        FsNode node = resolver.find(path, cwd);
        if (!(node instanceof DirectoryNode dir) || dir.getParent() == null)
            throw new IllegalArgumentException("Diretório inválido: " + path);
        if (!dir.getChildren().isEmpty())
            throw new IllegalArgumentException("Diretório não está vazio");
        for (DirectoryNode p = cwd; p != null; p = p.getParent())
            if (p == dir) throw new IllegalArgumentException("Não é possível remover o diretório atual (ou um ancestral dele)");
        dir.getParent().remove(dir.getName());
    }

    // ---------- NAVEGAÇÃO ----------
    public void cd(String path) {
        FsNode node = resolver.find(path, cwd);
        if (!(node instanceof DirectoryNode dir))
            throw new IllegalArgumentException("Diretório inválido: " + path);
        cwd = dir;
    }

    public String pwd() { return cwd.getPath(); }

    public AllocationStrategy getStrategy() { return strategy; }

    // ---------- ÁRVORE (Exemplo 1.1) ----------
    public String tree() {
        StringBuilder sb = new StringBuilder("/\n");
        printChildren(root, "", sb);
        return sb.toString();
    }

    private void printChildren(DirectoryNode dir, String prefix, StringBuilder sb) {
        var list = dir.getChildren().values().stream().toList();
        for (int i = 0; i < list.size(); i++) {
            FsNode n = list.get(i);
            boolean last = (i == list.size() - 1);
            sb.append(prefix).append(last ? "└── " : "├── ");
            if (n instanceof DirectoryNode d) {
                sb.append(d.getName()).append("/ [DIR]\n");
                printChildren(d, prefix + (last ? "    " : "│   "), sb);
            } else {
                FileNode f = (FileNode) n;
                sb.append(f.getName()).append(" (").append(formatSize(f.getSize())).append(") [ARQ]\n");
            }
        }
    }

    // ---------- RELATORIO ----------
    public String fsStatus(boolean details) {
        int bs = disk.getBlockSize();
        int total = disk.getTotalBlocks();
        long free = strategy.blockMap().stream()
                .filter(b -> b.type() == BlockType.LIVRE).count();

        StringBuilder sb = new StringBuilder();
        if (details) {
            sb.append(DiskMapRenderer.render(strategy, bs, total));
        } else {
            sb.append(String.format("Tamanho do Bloco de Disco: %d KB | Total de Blocos: %d (%d KB)%n",
                    bs / 1024, total, (long) bs * total / 1024));
            sb.append(String.format("Blocos ocupados: %d | Blocos livres: %d (estratégia: %s)%n%n",
                    total - free, free, strategy.name()));
        }
        sb.append(new FragmentationReport(strategy, bs).render());
        return sb.toString();
    }

    // ---------- UTILITÁRIOS ----------
    public static long parseSize(String s) {
        s = s.trim().toUpperCase().replace(" ", "");
        long value;
        if (s.endsWith("KB"))      value = Long.parseLong(s.replace("KB", "")) * 1024;
        else if (s.endsWith("MB")) value = Long.parseLong(s.replace("MB", "")) * 1024 * 1024;
        else if (s.endsWith("B"))  value = Long.parseLong(s.replace("B", ""));
        else                       value = Long.parseLong(s);
        if (value < 0) throw new IllegalArgumentException("Tamanho negativo");
        return value;
    }

    private String formatSize(long bytes) {
        return bytes % 1024 == 0 ? (bytes / 1024) + " KB" : bytes + " B";
    }

    private FileNode getFile(String path) {
        FsNode node = resolver.find(path, cwd);
        if (!(node instanceof FileNode f))
            throw new IllegalArgumentException("Arquivo não encontrado: " + path);
        return f;
    }

}
