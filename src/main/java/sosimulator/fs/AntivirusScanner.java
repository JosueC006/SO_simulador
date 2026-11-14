package sosimulator.fs;

import sosimulator.disk.BlockDevice;
import sosimulator.sec.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class AntivirusScanner {
    private static final List<String> SIGNATURES = List.of(
            "SIMULATED-VIRUS-SIGNATURE", "ROUBA_SENHAS", "RANSOM_ENCRYPT_ALL");

    private record Finding(String path, String status, String detail) {}

    private final BlockDevice disk;
    private final IntegrityRegistry integrity;
    private final SecurityContext sec;

    public AntivirusScanner(BlockDevice disk, IntegrityRegistry integrity, SecurityContext sec) {
        this.disk = disk;
        this.integrity = integrity;
        this.sec = sec;
    }

    public String scan(FsNode start) {
        List<FileNode> files = new ArrayList<>();
        collect(start, files);

        List<Finding> results = new ArrayList<>();
        int width = 1;
        for (FileNode f : files) {
            Finding r = inspect(f);
            results.add(r);
            width = Math.max(width, r.path().length());
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("[MÓDULO DE SEGURANÇA - VARREDURA DE INTEGRIDADE]%n"));
        sb.append(String.format("Analisando %d arquivos em busca de assinaturas maliciosas e hashes corrompidos...%n",
                files.size()));
        int alerts = 0;
        for (Finding r : results) {
            sb.append(String.format("- %-" + width + "s : %s%n", r.path(), r.status()));
            if (r.detail() != null) {
                sb.append("  ").append(r.detail()).append(System.lineSeparator());
                alerts++;
            }
        }
        sb.append(String.format("Varredura concluída: %d arquivo(s), %d alerta(s).%n", files.size(), alerts));
        return sb.toString();
    }

    private Finding inspect(FileNode f) {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        List<Integer> corrupted = new ArrayList<>();
        boolean anyRegistered = false;

        for (int b : f.getBlocks()) {
            byte[] data = disk.read(b);
            if (integrity.isRegistered(b)) {
                anyRegistered = true;
                if (!integrity.matches(b, data)) corrupted.add(b);
            }
            content.writeBytes(data);
        }

        String path = f.getPath();
        if (!corrupted.isEmpty()) {
            sec.audit().log("ANTIVIRUS: hash divergente em '" + path + "' (blocos " + corrupted + ")");
            return new Finding(path, "[ALERTA] Hash do bloco difere do registro oficial!",
                    "Resultado: Possível modificação direta não autorizada no(s) bloco(s) " + corrupted + " do disco.");
        }
        if (!f.isEncrypted()) {
            String text = new String(content.toByteArray(), StandardCharsets.ISO_8859_1);
            for (String sig : SIGNATURES) {
                if (text.contains(sig)) {
                    sec.audit().log("ANTIVIRUS: assinatura '" + sig + "' encontrada em '" + path + "'");
                    return new Finding(path, "[ALERTA] Assinatura maliciosa detectada: " + sig,
                            "Resultado: Arquivo suspeito. Recomenda-se removê-lo (rm).");
                }
            }
        }
        if (!anyRegistered) return new Finding(path, "[OK - Sem dados gravados]", null);
        return new Finding(path, f.isEncrypted() ? "[OK - Criptografado e Íntegro]" : "[OK - Íntegro]", null);
    }

    private void collect(FsNode n, List<FileNode> out) {
        if (n instanceof FileNode f) out.add(f);
        else if (n instanceof DirectoryNode d)
            for (FsNode c : d.getChildren().values()) collect(c, out);
    }
}
