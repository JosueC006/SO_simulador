package sosimulator;

import sosimulator.fs.FileSystem;
import sosimulator.io.*;
import sosimulator.raid.*;

import java.util.Scanner;

public class Shell {
    private final FileSystem fs;
    private final IoDevice io;
    private final RaidDevice rd;

    public Shell(FileSystem fs, IoDevice io, RaidDevice rd) { this.fs = fs; this.io = io; this.rd = rd; }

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
            case "mkdir" -> fs.mkdir(arg(t, 1));
            case "rmdir" -> fs.rmdir(arg(t, 1));
            case "create" -> {
                if (t.length < 4 || !t[2].equals("--size"))
                    throw new IllegalArgumentException("Uso: create <caminho> --size <tamanho>");
                fs.create(t[1], FileSystem.parseSize(t[3]));
            }
            case "rm" -> fs.rm(arg(t, 1));
            case "mv" -> fs.move(arg(t, 1), arg(t, 2));
            case "cd" -> fs.cd(arg(t, 1));
            case "pwd" -> System.out.println(fs.pwd());
            case "ls" -> System.out.print(fs.ls(t.length > 1 ? t[1] : "."));
            case "tree" -> System.out.print(fs.tree());
            case "write_file" -> {
                String path = arg(t, 1);
                String text = line.substring(line.indexOf(path) + path.length()).trim();
                if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\""))
                    text = text.substring(1, text.length() - 1);
                fs.write(path, text);
                System.out.print(io.pendingReport());
            }
            case "cat" -> System.out.println(fs.read(arg(t, 1)));
            case "fs_status" -> System.out.print(fs.fsStatus(t.length > 1 && t[1].equals("--details")));
            case "help" -> help();
            case "io_queue" -> System.out.print(io.pendingReport());
            case "io_flush" -> System.out.print(io.flush());
            case "io_head" -> io.setHead(Integer.parseInt(arg(t, 1)));
            case "io_req" -> {
                for (int i = 1; i < t.length; i++) io.enqueueTrack(Integer.parseInt(t[i]));
            }
            case "io_sched" -> {
                switch (arg(t, 1).toLowerCase()) {
                    case "fcfs" -> io.setScheduler(new FcfsScheduler());
                    case "sstf" -> io.setScheduler(new SstfScheduler());
                    case "scan" -> io.setScheduler(new ScanScheduler());
                    case "cscan" -> io.setScheduler(new CScanScheduler());
                    default -> throw new IllegalArgumentException("Use: fcfs, sstf, scan ou cscan");
                }
            }
            case "raid_status" -> System.out.print(rd.status());
            case "raid_last"   -> System.out.println(rd.lastOperation());
            case "raid_stripe" -> System.out.print(rd.stripeReport(Integer.parseInt(arg(t, 1))));
            case "raid_fail"   -> { rd.failDisk(Integer.parseInt(arg(t, 1)));
                System.out.println("* Falha forçada no Disco " + t[1] + "!"); }
            case "raid_replace"-> { rd.replaceDisk(Integer.parseInt(arg(t, 1)));
                System.out.println("Disco " + t[1] + " substituído e reconstruído [OK]"); }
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
