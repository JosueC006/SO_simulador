package sosimulator.proc;

import sosimulator.sec.AccessDeniedException;

import java.util.*;

public class ThreadManager {

    private enum TState {
        PRONTO("PRONTO"), EXECUTANDO("EXECUTANDO"), BLOQUEADO("BLOQUEADO"), CONCLUIDO("CONCLUÍDO");
        final String label;
        TState(String l) { label = l; }
    }

    /** type: 'L' = lock, 'U' = unlock, 'W' = work (1ms). */
    private record Step(char type, String mutex) {}

    private static class SimThread {
        final String name;
        final int pid;
        final List<Step> steps;
        int pc, runMs, blockedMs;
        TState state = TState.PRONTO;
        final Set<String> held = new LinkedHashSet<>();

        SimThread(String name, int pid, List<Step> steps) {
            this.name = name; this.pid = pid; this.steps = steps;
        }
    }

    private static class Mutex {
        final String name;
        SimThread holder;
        final Deque<SimThread> queue = new ArrayDeque<>();
        int contentions;

        Mutex(String name) { this.name = name; }
    }

    private final ProcessManager pm;
    private final Map<Integer, List<SimThread>> threads = new LinkedHashMap<>();
    private final Map<Integer, Map<String, Mutex>> mutexes = new HashMap<>();
    private final Map<Integer, Integer> lastIdx = new HashMap<>();

    public ThreadManager(ProcessManager pm) { this.pm = pm; }

    // ---------- criação ----------
    public String create(String proc, String name, String script, String user, boolean kernel) {
        Pcb p = owned(proc, user, kernel);
        if (p.state == ProcessState.CONCLUIDO)
            throw new IllegalStateException("O processo '" + proc + "' já está CONCLUÍDO");
        if (!name.matches("\\w+")) throw new IllegalArgumentException("Nome de thread inválido: " + name);
        List<SimThread> list = threads.computeIfAbsent(p.pid, k -> new ArrayList<>());
        for (SimThread t : list)
            if (t.name.equals(name)) throw new IllegalArgumentException("Já existe a thread " + name + " em " + proc);
        List<Step> steps = parse(script);
        list.add(new SimThread(name, p.pid, steps));
        return String.format("[THREAD CRIADA] %s no PID %d (%s) | %d passo(s) de 1ms | Estado: PRONTO%n",
                name, p.pid, p.name, steps.size());
    }

    private List<Step> parse(String script) {
        List<Step> steps = new ArrayList<>();
        for (String raw : script.split(";")) {
            String tok = raw.trim();
            if (tok.isEmpty()) continue;
            String[] w = tok.split("\\s+");
            if (w.length != 2) throw new IllegalArgumentException("Passo inválido: '" + tok + "'");
            switch (w[0].toLowerCase()) {
                case "lock"   -> steps.add(new Step('L', checkName(w[1])));
                case "unlock" -> steps.add(new Step('U', checkName(w[1])));
                case "work"   -> {
                    int n = ProcessManager.parseMs(w[1]);
                    if (n < 1) throw new IllegalArgumentException("work precisa de pelo menos 1ms");
                    for (int i = 0; i < n; i++) steps.add(new Step('W', null));
                }
                default -> throw new IllegalArgumentException("Operação desconhecida: '" + w[0] + "' (use lock, unlock, work)");
            }
        }
        if (steps.isEmpty()) throw new IllegalArgumentException("Roteiro vazio");
        return steps;
    }

    private String checkName(String n) {
        if (!n.matches("\\w+")) throw new IllegalArgumentException("Nome de mutex inválido: " + n);
        return n;
    }

    // ---------- execução ----------
    public String run(String proc, int maxMs, String user, boolean kernel) {
        Pcb p = owned(proc, user, kernel);
        List<SimThread> list = threads.get(p.pid);
        if (list == null || list.isEmpty()) throw new IllegalArgumentException("O processo não tem threads (use thread_create)");
        if (list.stream().allMatch(t -> t.state == TState.CONCLUIDO))
            return "Todas as threads deste processo já concluíram.\n";

        StringBuilder sb = new StringBuilder(String.format("[CONCORRÊNCIA DE THREADS EM PID %d (%s)]%n", p.pid, p.name));
        int rr = lastIdx.getOrDefault(p.pid, -1), ticks = 0;
        boolean deadlock = false;

        while (ticks < maxMs && list.stream().anyMatch(t -> t.state != TState.CONCLUIDO)) {
            int t = pm.clock;
            SimThread cur = nextReady(list, rr);
            if (cur == null) { deadlock = true; reportDeadlock(list, t, sb); break; }
            rr = list.indexOf(cur);

            for (SimThread o : list) if (o != cur && o.state == TState.BLOQUEADO) o.blockedMs++;
            cur.runMs++;
            cur.state = TState.EXECUTANDO;
            step(cur, t, sb);
            pm.clock = t + 1;
            ticks++;
        }
        lastIdx.put(p.pid, rr);

        if (!deadlock && ticks >= maxMs && list.stream().anyMatch(t -> t.state != TState.CONCLUIDO))
            sb.append(String.format("(Parou após %dms. Rode thread_run de novo para continuar.)%n", maxMs));
        sb.append(summary(list, p.pid));
        return sb.toString();
    }

    private void step(SimThread cur, int t, StringBuilder sb) {
        Step s = cur.steps.get(cur.pc);
        switch (s.type()) {
            case 'W' -> {
                cur.pc++;
                sb.append(String.format("[t=%dms] Thread %s executa 1ms de trabalho%s.%n", t, cur.name,
                        cur.held.isEmpty() ? "" : " dentro da Região Crítica " + cur.held));
            }
            case 'L' -> {
                Mutex m = mutex(cur.pid, s.mutex());
                sb.append(String.format("[t=%dms] Thread %s (PID %d) tenta acessar Região Crítica ('%s').%n",
                        t, cur.name, cur.pid, m.name));
                if (m.holder == null) {
                    m.holder = cur;
                    cur.held.add(m.name);
                    cur.pc++;
                    sb.append(String.format("        Mutex [LIVRE] -> %s adquire o Mutex [BLOQUEADO].%n", cur.name));
                } else if (m.holder == cur) {
                    cur.pc++;
                    sb.append(String.format("        ERRO: %s já é dono do Mutex '%s' (não recursivo). Passo ignorado.%n",
                            cur.name, m.name));
                } else {
                    m.contentions++;
                    m.queue.addLast(cur);
                    cur.state = TState.BLOQUEADO;
                    sb.append(String.format("        Mutex [BLOQUEADO por %s]!%n", m.holder.name));
                    sb.append(String.format("        - Mudança de Estado de %s: EXECUTANDO -> BLOQUEADO (Aguardando Mutex).%n",
                            cur.name));
                    return;
                }
            }
            default -> {
                Mutex m = mutex(cur.pid, s.mutex());
                cur.pc++;
                sb.append(String.format("[t=%dms] Thread %s libera o Mutex '%s'.%n", t, cur.name, m.name));
                if (m.holder != cur) {
                    sb.append(String.format("        ERRO: %s não é dona do Mutex '%s'. Passo ignorado.%n", cur.name, m.name));
                } else {
                    release(m, cur, t, sb);
                }
            }
        }
        if (cur.state == TState.BLOQUEADO) return;
        cur.state = TState.PRONTO;
        if (cur.pc >= cur.steps.size()) complete(cur, t, sb);
    }

    /** Libera o mutex; se há fila, repassa direto para a primeira thread. */
    private void release(Mutex m, SimThread owner, int t, StringBuilder sb) {
        owner.held.remove(m.name);
        SimThread next = m.queue.pollFirst();
        if (next == null) {
            m.holder = null;
            sb.append(String.format("        Mutex [LIVRE].%n"));
            return;
        }
        m.holder = next;
        next.held.add(m.name);
        next.pc++;                                   // o lock pendente foi concluído
        next.state = TState.PRONTO;
        sb.append(String.format("        Mutex repassado a %s: BLOQUEADO -> PRONTO (agora é a dona do Mutex).%n", next.name));
        if (next.pc >= next.steps.size()) complete(next, t, sb);
    }

    private void complete(SimThread th, int t, StringBuilder sb) {
        th.state = TState.CONCLUIDO;
        sb.append(String.format("[t=%dms] Thread %s CONCLUÍDA.%n", t + 1, th.name));
        for (String name : new ArrayList<>(th.held)) {
            sb.append(String.format("        AVISO: %s terminou com o Mutex '%s' preso -> liberação automática.%n",
                    th.name, name));
            release(mutex(th.pid, name), th, t, sb);
        }
    }

    private void reportDeadlock(List<SimThread> list, int t, StringBuilder sb) {
        sb.append(String.format("%n[DEADLOCK DETECTADO] em t=%dms: nenhuma thread pode prosseguir.%n", t));
        for (SimThread th : list) {
            if (th.state != TState.BLOQUEADO) continue;
            for (Mutex m : mutexes.get(th.pid).values())
                if (m.queue.contains(th))
                    sb.append(String.format("- %s espera o Mutex '%s', mantido por %s%n", th.name, m.name, m.holder.name));
        }
        sb.append(String.format("Causa: espera circular. Solução: todas as threads devem adquirir os mutexes na mesma ordem.%n"));
    }

    // ---------- status ----------
    public String status(String proc) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, List<SimThread>> e : threads.entrySet()) {
            Pcb p = pm.table.get(e.getKey());
            if (proc != null && (p == null || !p.name.equals(proc))) continue;
            sb.append(String.format("--- PID %d (%s) ---%n", e.getKey(), p == null ? "removido" : p.name));
            sb.append(summary(e.getValue(), e.getKey()));
        }
        return sb.length() == 0 ? "Nenhuma thread registrada.\n" : sb.toString();
    }

    private String summary(List<SimThread> list, int pid) {
        StringBuilder sb = new StringBuilder(String.format("%n--- RESUMO DAS THREADS ---%n"));
        sb.append(String.format("%-8s %-11s %-9s %-11s %s%n", "Thread", "Estado", "CPU (ms)", "Bloq. (ms)", "Progresso"));
        for (SimThread t : list)
            sb.append(String.format("%-8s %-11s %-9d %-11d %d/%d%n",
                    t.name, t.state.label, t.runMs, t.blockedMs, t.pc, t.steps.size()));
        Map<String, Mutex> ms = mutexes.get(pid);
        if (ms != null)
            for (Mutex m : ms.values())
                sb.append(String.format("Mutex '%s': %s | disputas: %d%n", m.name,
                        m.holder == null ? "LIVRE" : "BLOQUEADO por " + m.holder.name, m.contentions));
        return sb.toString();
    }

    // ---------- auxiliares ----------
    private SimThread nextReady(List<SimThread> list, int last) {
        for (int i = 1; i <= list.size(); i++) {
            SimThread t = list.get((last + i + list.size()) % list.size());
            if (t.state == TState.PRONTO) return t;
        }
        return null;
    }

    private Mutex mutex(int pid, String name) {
        return mutexes.computeIfAbsent(pid, k -> new LinkedHashMap<>()).computeIfAbsent(name, Mutex::new);
    }

    private Pcb owned(String proc, String user, boolean kernel) {
        Pcb p = pm.findByName(proc);
        if (p == null) throw new IllegalArgumentException("Processo não encontrado: " + proc);
        if (!kernel && !p.owner.equals(user))
            throw new AccessDeniedException("Apenas o dono ('" + p.owner + "') ou root pode usar threads de '" + proc + "'");
        return p;
    }
}
