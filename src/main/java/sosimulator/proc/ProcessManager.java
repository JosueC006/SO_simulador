package sosimulator.proc;

import sosimulator.io.IoDevice;
import sosimulator.mem.MemManager;
import sosimulator.sec.AccessDeniedException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ProcessManager {
    private static final Pattern SYSCALL = Pattern.compile(
            "\\s*(\\w+)\\s+at\\s+(\\d+)\\s*(?:ms)?\\s*\\(\\s*duration:\\s*(\\d+)\\s*(?:ms)?\\s*\\)\\s*",
            Pattern.CASE_INSENSITIVE);
    private static final long DEFAULT_NORMAL_BYTES = 16 * 1024;     // 4 páginas
    private static final long DEFAULT_CRITICAL_BYTES = 256 * 1024;

    private final MemManager mem;
    private final IoDevice io;                       // usado pelo motor no Bloco 2
    final Map<Integer, Pcb> table = new LinkedHashMap<>();
    private int nextKernelPid = 1;
    int clock = 0;
    private final CpuScheduler cpu;
    private final ThreadManager threads = new ThreadManager(this);

    public ProcessManager(MemManager mem, IoDevice io) {
        this.mem = mem;
        this.io = io;
        this.cpu = new CpuScheduler(this, mem, io);
    }

    public String schedule(String algorithm, int quantumMs) { return cpu.schedule(algorithm, quantumMs); }
    public String runSteps(String name, int steps, String user, boolean kernel) {
        return cpu.runSteps(name, steps, user, kernel);
    }
    public String metrics() { return cpu.metrics(); }

    public String threadCreate(String proc, String name, String script, String user, boolean kernel) {
        return threads.create(proc, name, script, user, kernel);
    }
    public String threadRun(String proc, int maxMs, String user, boolean kernel) {
        return threads.run(proc, maxMs, user, kernel);
    }
    public String threadStatus(String proc) { return threads.status(proc); }

    // ---------- criação ----------
    public String create(String name, boolean critical, int burst, int priority, long sizeBytes,
                         List<String> syscallSpecs, Integer arrival, String owner, int[] refs) {
        if (burst <= 0) throw new IllegalArgumentException("Burst deve ser maior que 0");
        if (priority < 1) throw new IllegalArgumentException("Prioridade deve ser 1 (mais alta) ou maior");
        if (arrival != null && arrival < 0) throw new IllegalArgumentException("Chegada inválida");
        Pcb old = findByName(name);
        if (old != null && old.state != ProcessState.CONCLUIDO)
            throw new IllegalArgumentException("Já existe processo ativo: " + name);

        // syscalls
        List<Syscall> list = new ArrayList<>();
        boolean random = false;
        for (String spec : syscallSpecs) {
            if (spec.trim().equalsIgnoreCase("random")) { random = true; continue; }
            Matcher m = SYSCALL.matcher(spec);
            if (!m.matches())
                throw new IllegalArgumentException("Syscall inválida: use \"read_disk at 3ms (duration: 4ms)\" ou \"random\"");
            int at = Integer.parseInt(m.group(2)), dur = Integer.parseInt(m.group(3));
            if (at < 1 || at >= burst)
                throw new IllegalArgumentException("O instante da syscall (tempo de CPU) deve ficar entre 1 e " + (burst - 1));
            if (dur < 1) throw new IllegalArgumentException("Duração da syscall deve ser maior que 0");
            for (Syscall s : list)
                if (s.atMs() == at) throw new IllegalArgumentException("Duas syscalls no mesmo instante: " + at + "ms");
            list.add(new Syscall(m.group(1).toLowerCase(), at, dur));
        }

        // validações de memória antes de reservar qualquer coisa
        long bytes = sizeBytes >= 0 ? sizeBytes : (critical ? DEFAULT_CRITICAL_BYTES : DEFAULT_NORMAL_BYTES);
        if (refs != null) {
            if (critical) throw new IllegalArgumentException("Processos críticos não usam paginação (--refs)");
            int pages = (int) Math.ceil((double) bytes / mem.paged().pageSize());
            for (int r : refs)
                if (r < 0 || r >= pages)
                    throw new IllegalArgumentException("Página " + r + " inválida: o processo tem " + pages + " páginas");
        }

        // memória (lança exceção se não couber; nada foi criado ainda)
        int pid;
        String alloc;
        if (critical) {
            String r = mem.createCritical(name, (int) Math.ceil(bytes / 1024.0));
            alloc = "Área Reservada contígua " + r.substring(r.indexOf(": ") + 2);
            pid = nextKernelPid++;
        } else {
            mem.createNormal(name, bytes);
            pid = mem.paged().pidOf(name);
            alloc = "Memória Virtual Paginada (Tabela de Páginas criada)";
        }

        if (old != null) table.remove(old.pid);           // reaproveita o nome de um processo concluído
        int arr = arrival != null ? arrival : clock;
        Pcb p = new Pcb(pid, name, critical, priority, burst, arr, owner, list, random, refs);
        table.put(pid, p);
        boolean ready = arr <= clock;
        if (ready) p.state = ProcessState.PRONTO;

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("[CRIAÇÃO DE PROCESSO] PID: %d | Nome: %s | Prioridade: %s%n",
                pid, name, priorityLabel(priority)));
        sb.append(String.format("Tipo         : %s | Dono: %s%n", critical ? "Crítico" : "Normal", owner));
        sb.append(String.format("Burst        : %d ms | Chegada: t=%dms%n", burst, arr));
        sb.append(String.format("Alocação     : %s%n", alloc));
        if (list.isEmpty() && !random) {
            sb.append(String.format("Syscall/I/O  : Nenhuma%n"));
        } else {
            String label = "Syscall/I/O  : ";
            for (Syscall s : p.syscalls) {
                sb.append(String.format("%sAgendada para t=%dms de CPU (Duração do Bloqueio: %dms) [%s]%n",
                        label, s.atMs(), s.durationMs(), s.name()));
                label = "               ";
            }
            if (random) sb.append(String.format("%sEvento Aleatório Habilitado%n", label));
        }
        sb.append(ready
                ? String.format("Estado Inicial: NOVO -> PRONTO%n")
                : String.format("Estado Inicial: NOVO (será admitido em t=%dms)%n", arr));
        return sb.toString();
    }

    // ---------- encerramento ----------
    public String terminate(String name, String user, boolean kernel) {
        Pcb p = findByName(name);
        if (p == null) throw new IllegalArgumentException("Processo não encontrado: " + name);
        if (!p.critical && !kernel && !p.owner.equals(user))
            throw new AccessDeniedException("Apenas o dono ('" + p.owner + "') ou root pode encerrar '" + name + "'");
        String memMsg = "";
        if (!p.memoryReleased) {
            memMsg = mem.terminate(name);
            p.memoryReleased = true;
        }
        table.remove(p.pid);
        return String.format("[ENCERRAMENTO] PID %d '%s' removido da tabela de processos (estado anterior: %s).%n%s",
                p.pid, name, p.state.label, memMsg);
    }

    // ---------- relatórios ----------
    public String ps() {
        if (table.isEmpty()) return "Nenhum processo registrado.\n";
        StringBuilder sb = new StringBuilder(String.format("%-4s %-18s %-8s %-5s %-6s %-9s %-11s %s%n",
                "PID", "NOME", "TIPO", "PRIO", "BURST", "RESTANTE", "ESTADO", "DONO"));
        for (Pcb p : table.values())
            sb.append(String.format("%-4d %-18s %-8s %-5d %-6d %-9d %-11s %s%n", p.pid, p.name,
                    p.critical ? "critical" : "normal", p.priority, p.burst, p.remaining, p.state.label, p.owner));
        sb.append(String.format("Relógio da simulação: t=%dms%n", clock));
        return sb.toString();
    }

    // ---------- consultas ----------
    public boolean exists(String name) { return findByName(name) != null; }
    public boolean isCritical(String name) { Pcb p = findByName(name); return p != null && p.critical; }
    public int clock() { return clock; }
    public List<Pcb> all() { return new ArrayList<>(table.values()); }

    Pcb findByName(String name) {
        for (Pcb p : table.values()) if (p.name.equals(name)) return p;
        return null;
    }

    static String priorityLabel(int p) {
        return p == 1 ? "1 (Alta)" : p == 2 ? "2 (Baixa)" : p + " (Nível " + p + ")";
    }

    public static int parseMs(String s) {
        String v = s.trim().toLowerCase();
        if (v.endsWith("ms")) v = v.substring(0, v.length() - 2).trim();
        try { return Integer.parseInt(v); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Tempo inválido: " + s); }
    }
}
