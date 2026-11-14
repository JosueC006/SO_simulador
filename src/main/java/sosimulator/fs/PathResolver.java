package sosimulator.fs;

import java.util.ArrayList;
import java.util.List;

public class PathResolver {

    private final DirectoryNode root;

    public PathResolver(DirectoryNode root) { this.root = root; }

    /** Quebra o caminho em partes já normalizadas (sem "." e ".."). */
    public List<String> normalize(String path, DirectoryNode cwd) {
        List<String> parts = new ArrayList<>();

        // Relativo: começa pelas partes do diretório corrente
        if (!path.startsWith("/")) {
            String cwdPath = cwd.getPath();
            for (String s : cwdPath.split("/"))
                if (!s.isEmpty()) parts.add(s);
        }

        for (String s : path.split("/")) {
            if (s.isEmpty() || s.equals(".")) continue;
            if (s.equals("..")) {
                if (!parts.isEmpty()) parts.remove(parts.size() - 1); // na raiz, fica na raiz
            } else {
                parts.add(s);
            }
        }
        return parts;
    }

    /** Caminho absoluto normalizado, ex.: "/a/../b" -> "/b". */
    public String absolute(String path, DirectoryNode cwd) {
        List<String> parts = normalize(path, cwd);
        return parts.isEmpty() ? "/" : "/" + String.join("/", parts);
    }

    /** Retorna o nó apontado pelo caminho, ou null se não existir. */
    public FsNode find(String path, DirectoryNode cwd) {
        FsNode current = root;
        for (String part : normalize(path, cwd)) {
            if (!(current instanceof DirectoryNode dir)) return null;
            current = dir.get(part);
            if (current == null) return null;
        }
        return current;
    }

    /** Retorna o diretório pai do caminho (para mkdir/create). Null se inválido. */
    public DirectoryNode findParent(String path, DirectoryNode cwd) {
        List<String> parts = normalize(path, cwd);
        if (parts.isEmpty()) return null; // a raiz não tem pai
        FsNode current = root;
        for (int i = 0; i < parts.size() - 1; i++) {
            if (!(current instanceof DirectoryNode dir)) return null;
            current = dir.get(parts.get(i));
            if (current == null) return null;
        }
        return current instanceof DirectoryNode d ? d : null;
    }

    /** Último componente do caminho (nome do arquivo/diretório). */
    public String baseName(String path, DirectoryNode cwd) {
        List<String> parts = normalize(path, cwd);
        return parts.isEmpty() ? "/" : parts.get(parts.size() - 1);
    }
}
