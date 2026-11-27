package sosimulator;

import sosimulator.fs.FileSystem;
import sosimulator.io.*;
import sosimulator.mem.*;
import sosimulator.raid.*;
import sosimulator.sec.*;

import java.nio.charset.StandardCharsets;
import java.util.Scanner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Shell {
    private final FileSystem fs;
    private final IoDevice io;
    private final RaidDevice rd;
    private final SecurityContext sec;
    private final MemManager mem;
    private final Scanner in = new Scanner(System.in);

    public Shell(FileSystem fs, IoDevice io, RaidDevice rd, SecurityContext sec, MemManager mem) {
        this.fs = fs; this.io = io; this.rd = rd; this.sec = sec; this.mem = mem;
    }

    public void run() {
        System.out.print(prompt() + " > ");
        System.out.println("Simulador de SO - digite 'help' para ver os comandos.");
        while (true) {
            System.out.print(fs.pwd() + " > ");
            if (!in.hasNextLine()) break;
            String line = in.nextLine().trim();
            if (line.isEmpty()) continue;
            if (line.equals("exit")) break;
            try {
                execute(line);
            } catch (AccessDeniedException e) {
                System.out.println(e.getMessage());
            } catch (Exception e) {
                System.out.println("Erro: " + e.getMessage());
            }
        }
    }

    private String opt(String line, String flag) {
        Matcher m = Pattern.compile(flag + "\\s+(?:\"([^\"]*)\"|(\\S+))").matcher(line);
        if (!m.find()) throw new IllegalArgumentException("Faltou a opção " + flag);
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    private String prompt() {
        if (!sec.session().isLoggedIn()) return "(sem login)";
        String m = sec.session().isKernel() ? "KERNEL" : "USUARIO";
        return sec.session().user().getName() + "|" + m + " " + fs.pwd();
    }

    private void execute(String line) {
        String[] t = line.split("\\s+");
        if (!sec.session().isLoggedIn() && !t[0].equals("login") && !t[0].equals("help"))
            throw new SecurityException("Faça login primeiro: login --user <nome>");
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
            case "read_file", "cat" -> {
                if (t.length > 2 && t[2].equals("--key")) System.out.println(fs.read(t[1], keyArg(line)));
                else System.out.println(fs.read(arg(t, 1)));
            }
            case "chmod" -> fs.chmod(arg(t, 2), Permissions.parseOctal(arg(t, 1)));
            case "chown" -> {                       // chown <usuario>[:grupo] <caminho>
                String[] og = arg(t, 1).split(":");
                fs.chown(arg(t, 2), og[0], og.length > 1 ? og[1] : null);
            }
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
            case "raid_status" -> {
                sec.requireKernel("raid_status");
                System.out.print(rd.status());
            }
            case "raid_last"   -> {
                sec.requireKernel("raid_last");
                System.out.println(rd.lastOperation());
            }
            case "raid_stripe" -> {
                System.out.print(rd.stripeReport(Integer.parseInt(arg(t, 1))));
                sec.requireKernel("raid_stripe");
            }
            case "raid_fail"   -> {
                sec.requireKernel("raid_fail");
                rd.failDisk(Integer.parseInt(arg(t, 1)));
                System.out.println("* Falha forçada no Disco " + t[1] + "!");
            }
            case "raid_replace"-> {
                sec.requireKernel("raid_replace");
                rd.replaceDisk(Integer.parseInt(arg(t, 1)));
                System.out.println("Disco " + t[1] + " substituído e reconstruído [OK]");
            }
            case "login" -> {
                if (t.length != 3 || !t[1].equals("--user"))
                    throw new IllegalArgumentException("Uso: login --user <nome>");
                System.out.print("Senha: ");
                String pass = in.nextLine();
                User u = sec.login(t[2], pass);
                System.out.printf("Autenticado com sucesso. Usuário: '%s' | Grupo: '%s' | Modo: %s%n",
                        u.getName(), u.primaryGroup(), sec.session().mode());
            }
            case "logout" -> { sec.logout(); System.out.println("Sessão encerrada."); }
            case "whoami" -> System.out.printf("%s | Grupos: %s | Modo: %s%n",
                    sec.session().user().getName(), sec.session().user().getGroups(), sec.session().mode());
            case "groupadd" -> { sec.requireKernel("groupadd"); sec.users().addGroup(arg(t, 1)); }
            case "useradd" -> {   // useradd <nome> <grupo> <senha>
                sec.requireKernel("useradd");
                sec.users().addUser(arg(t, 1), arg(t, 3), arg(t, 2));
            }
            case "usermod" -> {   // usermod <usuario> <grupo>  (adiciona a um grupo)
                sec.requireKernel("usermod");
                sec.users().addToGroup(arg(t, 1), arg(t, 2));
            }
            case "users" -> System.out.print(sec.users().list());
            case "audit_log" -> { sec.requireKernel("audit_log"); System.out.print(sec.audit().render()); }
            case "encrypt_file" -> {
                String path = arg(t, 1);
                fs.encrypt(path, keyArg(line));
                System.out.printf("Arquivo '%s' criptografado com sucesso.%n", path);
                System.out.println("Conteúdo gravado nos blocos físicos: \"" + fs.read(path) + "\"");
            }
            case "decrypt_file" -> {
                String path = arg(t, 1);
                fs.decrypt(path, keyArg(line));
                System.out.printf("Arquivo '%s' descriptografado com sucesso.%n", path);
            }
            case "antivirus_scan" -> System.out.print(fs.antivirusScan(arg(t, 1)));
            case "disk_tamper" -> {      // disk_tamper <bloco> <texto>: simula um ataque direto ao disco
                String[] p = line.split("\\s+", 3);
                if (p.length < 3) throw new IllegalArgumentException("Uso: disk_tamper <bloco> <texto>");
                int block = Integer.parseInt(p[1]);
                io.rawWrite(block, p[2].getBytes(StandardCharsets.UTF_8));
                System.out.println("[SIMULAÇÃO DE ATAQUE] Bloco " + block
                        + " alterado direto no disco, sem passar pelo sistema de arquivos.");
            }
            case "create_process" -> {
                String name = opt(line, "--name");
                long bytes = FileSystem.parseSize(opt(line, "--size"));
                switch (opt(line, "--type").toLowerCase()) {
                    case "critical" -> {
                        sec.requireKernel("create_process --type critical");
                        int kb = (int) Math.ceil(bytes / 1024.0);
                        System.out.println(mem.createCritical(name, kb));
                        sec.audit().log("PROCESSO CRÍTICO CRIADO: '" + name + "' (" + kb + " KB)");
                    }
                    case "normal" -> {
                        System.out.print(mem.createNormal(name, bytes));
                        sec.audit().log("PROCESSO NORMAL CRIADO: '" + name + "' (" + bytes + " bytes) por '"
                                + sec.session().user().getName() + "'");
                    }
                    default -> throw new IllegalArgumentException("Tipo inválido: use critical ou normal");
                }
            }
            case "terminate_process" -> {
                String name = opt(line, "--name");
                if (!mem.paged().exists(name)) sec.requireKernel("terminate_process (crítico)");
                System.out.print(mem.terminate(name));
                sec.audit().log("PROCESSO ENCERRADO: '" + name + "' por '" + sec.session().user().getName() + "'");
            }
            case "memory_status" -> {
                boolean frames = line.contains("--frames");
                if (line.contains("--reserved"))
                    System.out.print(mem.reservedReport() + System.lineSeparator() + mem.reservedOccupancy());
                else if (line.contains("--virtual"))
                    System.out.print(mem.virtualOccupancy(frames));
                else
                    System.out.print(mem.reservedOccupancy() + System.lineSeparator() + mem.virtualOccupancy(frames));
            }
            case "memory_compact" -> {
                sec.requireKernel("memory_compact");
                System.out.print(mem.compactReserved());
                sec.audit().log("COMPACTAÇÃO da área reservada executada");
            }
            case "translate_address" -> System.out.print(
                    mem.translate(opt(line, "--process"), Integer.parseInt(opt(line, "--page"))));
            case "load_page" -> System.out.print(
                    mem.loadPage(opt(line, "--process"), Integer.parseInt(opt(line, "--page"))));
            case "page_table" -> System.out.print(mem.pageTable(opt(line, "--process")));
            case "execute_step" -> {
                Matcher m = Pattern.compile("(\\d+)").matcher(opt(line, "--instruction"));
                if (!m.find()) throw new IllegalArgumentException("A instrução precisa citar uma página, ex.: \"LOAD_DATA Página 2\"");
                System.out.print(mem.execute(opt(line, "--process"), Integer.parseInt(m.group(1))));
            }
            case "set_replacement" -> {
                sec.requireKernel("set_replacement");
                ReplacementAlgorithm a = switch (arg(t, 1).toLowerCase()) {
                    case "lru" -> ReplacementAlgorithm.LRU;
                    case "second_chance", "segunda_chance" -> ReplacementAlgorithm.SEGUNDA_CHANCE;
                    case "fifo" -> ReplacementAlgorithm.FIFO;
                    default -> throw new IllegalArgumentException("Use: lru, second_chance ou fifo");
                };
                mem.setAlgorithm(a);
                System.out.println("Algoritmo de substituição: " + a.label);
            }
            case "paging_stats" -> System.out.print(mem.pagingStats());
            case "frag_report" -> System.out.print(mem.fragmentationReport());
            case "memory_report_interval" -> {
                sec.requireKernel("memory_report_interval");
                int n = Integer.parseInt(arg(t, 1));
                mem.setReportInterval(n);
                System.out.println(n == 0 ? "Relatório periódico desligado."
                        : "Relatório periódico a cada " + n + " operações de memória.");
            }
            default -> System.out.println("Comando desconhecido: " + t[0]);
        }
        if (java.util.Set.of("create_process", "terminate_process", "execute_step",
                "load_page", "load_range", "memory_compact").contains(t[0]))
            System.out.print(mem.tick());
    }

    private String arg(String[] t, int i) {
        if (t.length <= i) throw new IllegalArgumentException("Faltam argumentos para '" + t[0] + "'");
        return t[i];
    }

    private String keyArg(String line) {
        int i = line.indexOf("--key");
        if (i < 0) throw new IllegalArgumentException("Uso: <comando> <caminho> --key \"chave\"");
        String key = line.substring(i + 5).trim();
        if (key.length() >= 2 && key.startsWith("\"") && key.endsWith("\""))
            key = key.substring(1, key.length() - 1);
        if (key.isEmpty()) throw new IllegalArgumentException("Chave vazia");
        return key;
    }

    private void help() {
        System.out.println("""
            === SISTEMA DE ARQUIVOS ===
            mkdir <caminho>                      rmdir <caminho>
            create <caminho> --size 10KB         rm <caminho>
            mv <origem> <destino>                cd <caminho> | pwd | tree
            ls [caminho]                         write_file <caminho> "texto"
            read_file <caminho> (ou cat)         fs_status [--details]

            === ENTRADA/SAÍDA ===
            io_queue                             io_flush
            io_head <trilha>                     io_req <trilha> [<trilha> ...]
            io_sched fcfs|sstf|scan|cscan        (exige kernel)

            === RAID ===
            raid_status                          raid_last
            raid_stripe <linha>                  raid_fail <disco>      (kernel)
            raid_replace <disco>   (kernel)

            === SEGURANÇA ===
            login --user <nome>                  logout | whoami | users
            groupadd <grupo>                     (kernel)
            useradd <nome> <grupo> <senha>       (kernel)
            usermod <usuario> <grupo>            (kernel)
            chmod <755> <caminho>                chown <usuario>[:grupo] <caminho>  (kernel)
            encrypt_file <caminho> --key "k"     decrypt_file <caminho> --key "k"
            read_file <caminho> --key "k"        antivirus_scan <caminho>  (kernel)
            disk_tamper <bloco> <texto>          audit_log              (kernel)
            
            === MEMÓRIA ===
            login --user root
            create_process --name "Kernel_DiskDriver" --size 512KB --type critical
            create_process --name "Kernel_NetDriver" --size 1024KB --type critical
            create_process --name "Kernel_CryptoEngine" --size 512KB --type critical
            terminate_process --name "Kernel_NetDriver"
            memory_status --reserved
            create_process --name "Kernel_Big" --size 1536KB --type critical
            memory_compact --reserved
            create_process --name "Kernel_Big" --size 1536KB --type critical
            translate_address --process X --page N
            load_page --process X --page N (provisório)
            page_table --process X
            memory_status [--reserved | --virtual [--frames]]
            frag_report
            memory_report_interval <N> (kernel)

            exit""");
    }
}
