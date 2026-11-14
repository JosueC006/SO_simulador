package sosimulator;

import sosimulator.fs.FileSystem;

import java.util.Scanner;

public class Shell {
    private final FileSystem fs;

    public Shell(FileSystem fs) { this.fs = fs; }

    public void run() {
        Scanner in = new Scanner(System.in);
        System.out.println("Simulador de SO - digite 'help' para ver os comandos.");
        while (true) {
            System.out.print(fs.pwd() + " > ");
            if (!in.hasNextLine()) break;
            String line = in.nextLine().trim();
            if (line.isEmpty()) continue;
            if (line.equals("exit")) break;
            try {
                execute(line);
            } catch (Exception e) {
                System.out.println("Erro: " + e.getMessage());
            }
        }
    }

    private void execute(String line) {
        String[] t = line.split("\\s+");
        switch (t[0]) {
            case "mkdir"  -> fs.mkdir(arg(t, 1));
            case "rmdir"  -> fs.rmdir(arg(t, 1));
            case "create" -> {
                if (t.length < 4 || !t[2].equals("--size"))
                    throw new IllegalArgumentException("Uso: create <caminho> --size <tamanho>");
                fs.create(t[1], FileSystem.parseSize(t[3]));
            }
            case "rm"     -> fs.rm(arg(t, 1));
            case "mv"     -> fs.move(arg(t, 1), arg(t, 2));
            case "cd"     -> fs.cd(arg(t, 1));
            case "pwd"    -> System.out.println(fs.pwd());
            case "ls"     -> System.out.print(fs.ls(t.length > 1 ? t[1] : "."));
            case "tree"   -> System.out.print(fs.tree());
            case "write"  -> {
                String path = arg(t, 1);
                String text = line.substring(line.indexOf(path) + path.length()).trim();
                fs.write(path, text);
            }
            case "cat"       -> System.out.println(fs.read(arg(t, 1)));
            case "fs_status" -> System.out.print(fs.fsStatus(t.length > 1 && t[1].equals("--details")));
            case "help"      -> help();
            default -> System.out.println("Comando desconhecido: " + t[0]);
        }
    }

    private String arg(String[] t, int i) {
        if (t.length <= i) throw new IllegalArgumentException("Faltam argumentos para '" + t[0] + "'");
        return t[i];
    }

    private void help() {
        System.out.println("""
                mkdir <caminho>              rmdir <caminho>
                create <caminho> --size 10KB rm <caminho>
                mv <origem> <destino>        cd <caminho> | pwd | ls [caminho] | tree
                write <caminho> <texto>      cat <caminho>
                fs_status                    exit""");
    }
}
