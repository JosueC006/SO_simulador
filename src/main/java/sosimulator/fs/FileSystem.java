package sosimulator.fs;

import sosimulator.alloc.*;
import sosimulator.disk.BlockDevice;
import sosimulator.sec.*;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class FileSystem {
    private final BlockDevice disk;
    private final AllocationStrategy strategy;
    private final DirectoryNode root = new DirectoryNode("");
    private final PathResolver resolver = new PathResolver(root);
    private DirectoryNode cwd = root;
    private final SecurityContext sec;
    private final AccessController access;
    private final IntegrityRegistry integrity;

    public FileSystem(BlockDevice disk, AllocationStrategy strategy, SecurityContext sec) {
        this.disk = disk;
        this.strategy = strategy;
        this.sec = sec;
        this.access = new AccessController(sec);
        root.setMetaBlock(strategy.allocateRoot(root::getPath));
        root.setOwner("root"); root.setGroup("admin"); root.setMode(0755);
        this.integrity = new IntegrityRegistry(disk.getBlockSize());
    }

    // ---------- SEGURNÇA ----------
    private void check(FsNode n, Action a) {
        access.check(n.getPath(), n.getOwner(), n.getGroup(), n.getMode(), a);
    }

    /** Novo nó pertence a quem o criou. */
    private void own(FsNode n, int mode) {
        User u = sec.session().user();
        n.setOwner(u.getName());
        n.setGroup(u.primaryGroup());
        n.setMode(mode);
    }

    private FsNode node(String path) {
        FsNode n = resolver.find(path, cwd);
        if (n == null) throw new IllegalArgumentException("Não encontrado: " + path);
        return n;
    }

    public void encrypt(String path, String key) {
        FileNode file = getFile(path);
        check(file, Action.LEITURA);
        check(file, Action.ESCRITA);
        if (file.isEncrypted()) throw new IllegalStateException("Arquivo já está criptografado");

        byte[] raw = readBytes(file, (int) file.getSize());
        int len = raw.length;
        while (len > 0 && raw[len - 1] == 0) len--;               // remove o preenchimento com zeros
        byte[] cipher = CryptoService.encrypt(Arrays.copyOf(raw, len), key);

        storeBytes(file, cipher, (int) file.getSize());           // cifra ANTES de ir ao bloco físico
        file.setEncrypted(true);
        file.setStoredLength(cipher.length);
        sec.audit().log("ENCRYPT: '" + file.getPath() + "' por '" + sec.session().user().getName() + "'");
    }

    public void decrypt(String path, String key) {
        FileNode file = getFile(path);
        check(file, Action.LEITURA);
        check(file, Action.ESCRITA);
        if (!file.isEncrypted()) throw new IllegalStateException("Arquivo não está criptografado");

        byte[] plain;
        try {
            plain = CryptoService.decrypt(readBytes(file, file.getStoredLength()), key);
        } catch (SecurityException e) {
            sec.audit().log("DECRYPT FALHOU: '" + file.getPath() + "' por '" + sec.session().user().getName() + "'");
            throw e;
        }
        int previous = file.getStoredLength();
        file.setEncrypted(false);
        file.setStoredLength(0);
        storeBytes(file, plain, previous);
        sec.audit().log("DECRYPT: '" + file.getPath() + "' por '" + sec.session().user().getName() + "'");
    }

    public String antivirusScan(String path) {
        sec.requireKernel("antivirus_scan");
        return new AntivirusScanner(disk, integrity, sec).scan(node(path));
    }

    // ---------- CREATE ----------
    public void mkdir(String path) {
        DirectoryNode parent = resolver.findParent(path, cwd);
        if (parent == null) throw new IllegalArgumentException("Caminho inválido: " + path);
        check(parent, Action.ESCRITA);
        String name = resolver.baseName(path, cwd);
        if (parent.get(name) != null) throw new IllegalArgumentException("Já existe: " + path);
        DirectoryNode dir = new DirectoryNode(name);
        own(dir, 0755);
        parent.add(dir);
    }

    public void create(String path, long size) {
        DirectoryNode parent = resolver.findParent(path, cwd);
        if (parent == null) throw new IllegalArgumentException("Caminho inválido: " + path);
        check(parent, Action.ESCRITA);
        String name = resolver.baseName(path, cwd);
        if (parent.get(name) != null) throw new IllegalArgumentException("Já existe: " + path);

        FileNode file = new FileNode(name, size);
        own(file, 0644);
        FileAllocation alloc = strategy.allocateFile(file::getPath, size); // pode lançar erro de disco cheio
        file.setMetaBlock(alloc.inodeBlock());
        file.setBlocks(alloc.dataBlocks());
        parent.add(file);
    }

    // ---------- UPDATE ----------
    public void write(String path, String text) {
        FileNode file = getFile(path);
        check(file, Action.ESCRITA);
        if (file.isEncrypted())
            throw new IllegalStateException("Arquivo criptografado: use decrypt_file antes de gravar");
        storeBytes(file, text.getBytes(StandardCharsets.UTF_8), 0);
    }

    public void move(String oldPath, String newPath) {
        FsNode node = resolver.find(oldPath, cwd);
        if (node == null || node.getParent() == null)
            throw new IllegalArgumentException("Origem inválida: " + oldPath);
        DirectoryNode newParent = resolver.findParent(newPath, cwd);
        String newName = resolver.baseName(newPath, cwd);
        if (newParent == null || newParent.get(newName) != null)
            throw new IllegalArgumentException("Destino inválido: " + newPath);
        check(node.getParent(), Action.ESCRITA);
        check(newParent, Action.ESCRITA);

        for (DirectoryNode p = newParent; p != null; p = p.getParent())
            if (p == node) throw new IllegalArgumentException("Não é possível mover um diretório para dentro dele mesmo");

        node.getParent().remove(node.getName());
        node.setName(newName);
        newParent.add(node);
    }

    // ---------- READ ----------
    public String read(String path) {
        FileNode file = getFile(path);
        check(file, Action.LEITURA);
        if (file.isEncrypted()) {
            byte[] raw = readBytes(file, file.getStoredLength());
            return "0x" + CryptoService.hex(raw, 12) + "... (Encrypted Ciphertext)";
        }
        byte[] out = readBytes(file, (int) file.getSize());
        return new String(out, StandardCharsets.UTF_8).replace("\0", "");
    }

    /** Lê descriptografando com a chave, sem alterar o disco. */
    public String read(String path, String key) {
        FileNode file = getFile(path);
        check(file, Action.LEITURA);
        if (!file.isEncrypted()) return read(path);
        byte[] plain = CryptoService.decrypt(readBytes(file, file.getStoredLength()), key);
        return new String(plain, StandardCharsets.UTF_8);
    }

    public String ls(String path) {
        FsNode node = resolver.find(path, cwd);
        if (!(node instanceof DirectoryNode dir))
            throw new IllegalArgumentException("Não é diretório: " + path);
        check(dir, Action.LEITURA);
        StringBuilder sb = new StringBuilder();
        for (FsNode c : dir.getChildren().values())
            sb.append(c instanceof DirectoryNode ? "[DIR] " : "[ARQ] ").append(c.getName()).append("\n");
        return sb.toString();
    }

    // ---------- DELETE ----------
    public void rm(String path) {
        FileNode file = getFile(path);
        check(file.getParent(), Action.ESCRITA);
        for (int b : file.getBlocks()) integrity.forget(b);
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
        check(dir.getParent(), Action.ESCRITA);
        dir.getParent().remove(dir.getName());
    }

    // ---------- NAVEGAÇÃO ----------
    public void cd(String path) {
        FsNode node = resolver.find(path, cwd);
        if (!(node instanceof DirectoryNode dir))
            throw new IllegalArgumentException("Diretório inválido: " + path);
        check(dir, Action.EXECUCAO);
        cwd = dir;
    }

    public String pwd() { return cwd.getPath(); }

    public void chmod(String path, int mode) {
        FsNode n = node(path);
        User u = sec.session().user();
        if (!sec.session().isKernel() && !u.getName().equals(n.getOwner())) {
            sec.audit().log("NEGADO: '" + u.getName() + "' tentou chmod em '" + n.getPath() + "'");
            throw new AccessDeniedException("Apenas o proprietário ou root pode alterar permissões de " + n.getPath());
        }
        n.setMode(mode);
        sec.audit().log(String.format("CHMOD: '%s' -> %s por '%s'", n.getPath(), Permissions.toOctal(mode), u.getName()));
    }

    public void chown(String path, String owner, String group) {
        sec.requireKernel("chown");
        FsNode n = node(path);
        if (sec.users().get(owner) == null) throw new IllegalArgumentException("Usuário não existe: " + owner);
        if (group != null && !sec.users().groupExists(group))
            throw new IllegalArgumentException("Grupo não existe: " + group);
        n.setOwner(owner);
        if (group != null) n.setGroup(group);
        sec.audit().log(String.format("CHOWN: '%s' -> %s:%s", n.getPath(), n.getOwner(), n.getGroup()));
    }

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

    /** Grava 'data' nos blocos do arquivo; 'previousLength' limpa blocos que tinham conteúdo antigo. */
    private void storeBytes(FileNode file, byte[] data, int previousLength) {
        int bs = disk.getBlockSize();
        int[] blocks = file.getBlocks();
        if (data.length > (long) blocks.length * bs)
            throw new IllegalArgumentException("Conteúdo maior que o espaço alocado");
        int count = (int) Math.ceil((double) Math.max(data.length, previousLength) / bs);
        for (int i = 0; i < count; i++) {
            int from = i * bs;
            byte[] chunk = from >= data.length
                    ? new byte[0]
                    : Arrays.copyOfRange(data, from, Math.min(from + bs, data.length));
            disk.write(blocks[i], chunk);
            integrity.record(blocks[i], chunk);          // registro oficial de integridade
        }
    }

    private byte[] readBytes(FileNode file, int length) {
        int bs = disk.getBlockSize();
        byte[] out = new byte[length];
        int[] blocks = file.getBlocks();
        for (int i = 0; i < blocks.length; i++) {
            int from = i * bs;
            if (from >= length) break;
            byte[] block = disk.read(blocks[i]);
            System.arraycopy(block, 0, out, from, Math.min(bs, length - from));
        }
        return out;
    }

}
