package sosimulator.proc;

import sosimulator.io.IoDevice;
import sosimulator.mem.MemManager;
import sosimulator.mem.PagedMemory;
import sosimulator.sec.AccessDeniedException;

import java.util.*;

public class CpuScheduler {
    private enum Outcome { CONTINUE, DONE, BLOCKED }

    private final ProcessManager pm;
    private final MemManager mem;
    private final IoDevice io;
    private final Random rnd = new Random(42);               // semente fixa: demonstração reproduzível
    private final Map<Integer, Long> readySeq = new HashMap<>(); // ordem de chegada na fila de pronto
    private long seqCounter = 0;
    private boolean priorityMode = true;                     // false = Round-Robin puro
    private int lastPid = -1, simStart = -1;
    private int contextSwitches, busyTicks, idleTicks;
    private Syscall lastSyscall;
    private int lastTrack = -1;
    private final Random pageRnd = new Random(7);
    private PagedMemory.RefResult lastRef;
    private final Map<Integer, String[]> frameRows = new LinkedHashMap<>();
    private int refHits, refFaults;

    public CpuScheduler(ProcessManager pm, MemManager mem, IoDevice io) {
        this.pm = pm;
        this.mem = mem;
        this.io = io;
    }

    // =====================================================================
    //  schedule: roda até todos os processos concluírem
    // =====================================================================
    public String schedule(String algorithm, int quantum) {
        if (quantum < 1) throw new IllegalArgumentException("Quantum deve ser maior que 0");
        switch (algorithm.toLowerCase()) {
            case "priority_rr", "priority-rr" -> priorityMode = true;
            case "rr" -> priorityMode = false;
            default -> throw new IllegalArgumentException("Algoritmos disponíveis: Priority_RR ou RR");
        }
        if (!active()) return "Nenhum processo para escalonar.\n";

        frameRows.clear();

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("--- ESCALONADOR: %s | Quantum %dms ---%n",
                priorityMode ? "Priority_RR (Prioridades + Round-Robin)" : "RR (Round-Robin puro)", quantum));
        sb.append(initialQueues());
        sb.append(String.format("%n--- LINHA DO TEMPO DA CPU ---%n"));

        int t = pm.clock;
        if (simStart < 0) simStart = t;
        Pcb running = null;
        int segStart = t, quantumLeft = 0, idleStart = -1, guard = 0;

        while (active()) {
            if (++guard > 100_000) { sb.append("Limite de segurança atingido.\n"); break; }

            StringBuilder ev = new StringBuilder();
            beginTick(t, ev);

            if (running != null) {                           // preempção por prioridade maior
                Pcb best = pickReady();
                if (best != null && key(best) < key(running)) {
                    sb.append(seg(segStart, t, running, String.format(
                            "Preemptado por PID %d (prioridade maior) -> Volta p/ Fila P%d", best.pid, key(running))));
                    markReady(running);
                    running = null;
                }
            } else if (idleStart >= 0 && (ev.length() > 0 || pickReady() != null)) {
                sb.append(String.format("[%dms - %dms] CPU ociosa%n", idleStart, t));
                idleStart = -1;
            }
            sb.append(ev);

            if (running == null) {
                Pcb next = pickReady();
                if (next == null) {                          // nada pronto: CPU ociosa
                    if (idleStart < 0) idleStart = t;
                    idleTick(t++);
                    continue;
                }
                dispatch(next);
                running = next;
                segStart = t;
                quantumLeft = quantum;
            }

            Outcome out = execute(running, t);
            t++;
            quantumLeft--;

            if (out == Outcome.DONE) {
                sb.append(seg(segStart, t, running, "PID " + running.pid + " CONCLUÍDO!"));
                running = null;
            } else if (out == Outcome.BLOCKED) {
                sb.append(seg(segStart, t, running, String.format(
                        "Dispara Syscall '%s'%s -> BLOQUEADO (até t=%dms)",
                        lastSyscall.name(), lastTrack >= 0 ? " (trilha " + lastTrack + ")" : "", running.wakeAt)));
                running = null;
            } else if (quantumLeft == 0) {
                sb.append(seg(segStart, t, running, String.format(
                        "Quantum %dms expirou -> Volta p/ Fila P%d", quantum, key(running))));
                markReady(running);
                running = null;
            }
        }
        if (idleStart >= 0) sb.append(String.format("[%dms - %dms] CPU ociosa%n", idleStart, t));

        sb.append(frameSummary());
        sb.append(metrics());
        return sb.toString();
    }

    // =====================================================================
    //  run_simulation: executa N ms de UM processo (modo passo a passo)
    // =====================================================================
    public String runSteps(String name, int steps, String user, boolean kernel) {
        Pcb p = pm.findByName(name);
        if (p == null) throw new IllegalArgumentException("Processo não encontrado: " + name);
        if (!kernel && !p.owner.equals(user))
            throw new AccessDeniedException("Apenas o dono ('" + p.owner + "') ou root pode executar '" + name + "'");
        if (steps < 1) throw new IllegalArgumentException("Número de passos inválido");
        if (simStart < 0) simStart = pm.clock;
        frameRows.clear();

        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= steps; i++) {
            int t = pm.clock;
            StringBuilder ev = new StringBuilder();
            beginTick(t, ev);
            sb.append(ev);

            if (p.state == ProcessState.CONCLUIDO) {
                sb.append(String.format("PID %d já está CONCLUÍDO.%n", p.pid));
                break;
            }
            if (p.state == ProcessState.NOVO) {
                sb.append(String.format("PID %d ainda não chegou (admissão em t=%dms). Use 'schedule' para avançar o tempo.%n",
                        p.pid, p.arrival));
                break;
            }
            if (p.state == ProcessState.BLOQUEADO) {
                sb.append(String.format("PID %d está BLOQUEADO até t=%dms. Use 'schedule' para o escalonador seguir com os demais.%n",
                        p.pid, p.wakeAt));
                break;
            }

            dispatch(p);
            sb.append(String.format("%n--- STEP %d (t=%dms) | Executando PID %d ---%n", i, t + 1, p.pid));
            Outcome out = execute(p, t);
            sb.append(describeRef());
            sb.append(String.format("CPU executa 1ms de '%s' (restante: %d ms)%n", p.name, p.remaining));

            if (out == Outcome.DONE) {
                sb.append(String.format("%n[PROCESSO CONCLUÍDO] PID %d finalizou em t=%dms | TAT=%dms | WT=%dms | memória liberada.%n",
                        p.pid, p.finishTime, p.finishTime - p.arrival, p.waitTime));
                break;
            }
            if (out == Outcome.BLOCKED) {
                sb.append(String.format("%n--- CONTINUAÇÃO DA EXECUÇÃO (t=%dms) ---%n", t + 1));
                sb.append(String.format("[SYSCALL DETECTADA]: PID %d atingiu a instrução '%s' agendada para %dms de CPU!%n",
                        p.pid, lastSyscall.name(), lastSyscall.atMs()));
                sb.append(String.format("- Mudança de Estado: EXECUTANDO -> BLOQUEADO (%s).%n",
                        lastSyscall.isDisk() ? "E/S de Disco" : "E/S"));
                sb.append(String.format("- Tempo de Retorno Previsto do Bloqueio: %dms (Desbloqueio em t=%dms).%n",
                        lastSyscall.durationMs(), p.wakeAt));
                if (lastTrack >= 0)
                    sb.append(String.format("- Requisição de E/S enfileirada na trilha %d (veja io_queue).%n", lastTrack));
                sb.append(String.format("- CPU liberada -> Escalonador seleciona próximo processo da Fila de Pronto (use 'schedule').%n"));
                break;
            }
        }
        if (p.state == ProcessState.EXECUTANDO) markReady(p);
        sb.append(frameSummary());
        return sb.toString();
    }

    // =====================================================================
    //  métricas
    // =====================================================================
    public String metrics() {
        List<Pcb> done = new ArrayList<>();
        for (Pcb p : pm.table.values()) if (p.state == ProcessState.CONCLUIDO) done.add(p);
        if (done.isEmpty()) return "Nenhum processo concluído ainda: sem métricas.\n";

        int[] w = {8, 10, 7, 7, 9, 9, 9, 8};
        StringBuilder sb = new StringBuilder(String.format("%n================ MÉTRICAS FINAIS DO ESCALONADOR ================%n"));
        sb.append(border(w));
        sb.append(row(w, "Processo", "Prioridade", "Chegada", "Burst", "Espera WT", "Bloq. E/S", "TAT", "Resposta"));
        sb.append(border(w));
        double sumWt = 0, sumTat = 0, sumRt = 0;
        for (Pcb p : done) {
            int tat = p.finishTime - p.arrival, rt = p.firstRun - p.arrival;
            sumWt += p.waitTime; sumTat += tat; sumRt += rt;
            sb.append(row(w, "PID " + p.pid, String.valueOf(p.priority), p.arrival + " ms", p.burst + " ms",
                    p.waitTime + " ms", p.blockedTime + " ms", tat + " ms", rt + " ms"));
        }
        sb.append(border(w));

        int n = done.size(), span = busyTicks + idleTicks;
        sb.append(String.format(Locale.US, "* Tempo Médio de Espera (AWT)  : %.2f ms%n", sumWt / n));
        sb.append(String.format(Locale.US, "* Tempo Médio de Retorno (ATT) : %.2f ms%n", sumTat / n));
        sb.append(String.format(Locale.US, "* Tempo Médio de Resposta      : %.2f ms%n", sumRt / n));
        sb.append(String.format("* Trocas de Contexto Totais    : %d troca(s)%n", contextSwitches));
        int refs = refHits + refFaults;
        sb.append(String.format(Locale.US, "* Referências a Páginas      : %d (hits: %d, page faults: %d | taxa de falha: %.1f%%)%n",
                refs, refHits, refFaults, refs == 0 ? 0.0 : 100.0 * refFaults / refs));
        sb.append(String.format(Locale.US, "* Utilização Global da CPU     : %.0f%% (ocupada %d ms, ociosa %d ms)%n",
                span == 0 ? 0.0 : 100.0 * busyTicks / span, busyTicks, idleTicks));
        sb.append(String.format("* Vazão                        : %d processo(s) concluído(s) em %d ms%n",
                n, pm.clock - Math.max(simStart, 0)));
        sb.append("================================================================\n");
        return sb.toString();
    }

    // =====================================================================
    //  núcleo: 1 ms de simulação
    // =====================================================================
    /** Eventos que acontecem no início do instante t: sorteio de E/S aleatória, chegadas e desbloqueios. */
    private void beginTick(int t, StringBuilder ev) {
        for (Pcb p : pm.table.values())
            if (p.state != ProcessState.CONCLUIDO) armRandom(p, t, ev);
        for (Pcb p : pm.table.values()) {
            if (p.state == ProcessState.NOVO && p.arrival <= t) {
                markReady(p);
                ev.append(String.format("[%dms] Evento: PID %d (%s) admitido: NOVO -> PRONTO%n", t, p.pid, p.name));
            } else if (p.state == ProcessState.BLOQUEADO && p.wakeAt <= t) {
                markReady(p);
                p.wakeAt = -1;
                ev.append(String.format("[%dms] Evento E/S: PID %d (%s) encerra E/S -> BLOQUEADO -> PRONTO%n",
                        t, p.pid, p.name));
            }
        }
    }

    /** Executa 1 ms de CPU do processo p no instante t. */
    private Outcome execute(Pcb p, int t) {
        p.state = ProcessState.EXECUTANDO;
        referencePage(p, t);
        if (p.firstRun < 0) p.firstRun = t;
        p.remaining--;
        p.cpuUsed++;
        busyTicks++;
        for (Pcb o : pm.table.values()) {
            if (o == p) continue;
            if (o.state == ProcessState.PRONTO) o.waitTime++;
            else if (o.state == ProcessState.BLOQUEADO) o.blockedTime++;
        }
        pm.clock = t + 1;
        lastTrack = -1;

        if (p.remaining == 0) {
            p.state = ProcessState.CONCLUIDO;
            p.finishTime = t + 1;
            if (!p.memoryReleased) {
                try { mem.terminate(p.name); } catch (RuntimeException ignored) { }
                p.memoryReleased = true;
            }
            return Outcome.DONE;
        }
        if (p.nextSyscall < p.syscalls.size() && p.cpuUsed == p.syscalls.get(p.nextSyscall).atMs()) {
            Syscall s = p.syscalls.get(p.nextSyscall++);
            p.state = ProcessState.BLOQUEADO;
            p.wakeAt = t + 1 + s.durationMs();
            lastSyscall = s;
            if (s.isDisk()) {                                // integração com a Etapa 2
                try {
                    lastTrack = Math.floorMod(p.pid * 37 + s.atMs() * 11, 200);
                    io.enqueueTrack(lastTrack);
                } catch (RuntimeException e) { lastTrack = -1; }
            }
            return Outcome.BLOCKED;
        }
        return Outcome.CONTINUE;
    }

    private void idleTick(int t) {
        idleTicks++;
        for (Pcb o : pm.table.values()) if (o.state == ProcessState.BLOQUEADO) o.blockedTime++;
        pm.clock = t + 1;
    }

    private void dispatch(Pcb p) {
        if (lastPid != -1 && lastPid != p.pid) contextSwitches++;
        lastPid = p.pid;
    }

    // =====================================================================
    //  auxiliares
    // =====================================================================
    private boolean active() {
        return pm.table.values().stream().anyMatch(p -> p.state != ProcessState.CONCLUIDO);
    }

    private int key(Pcb p) { return priorityMode ? p.priority : 1; }

    private void markReady(Pcb p) {
        p.state = ProcessState.PRONTO;
        readySeq.put(p.pid, ++seqCounter);
    }

    private Comparator<Pcb> readyOrder() {
        return Comparator.comparingInt((Pcb p) -> key(p))
                .thenComparingLong(p -> readySeq.getOrDefault(p.pid, 0L))
                .thenComparingInt(p -> p.pid);
    }

    private Pcb pickReady() {
        return pm.table.values().stream()
                .filter(p -> p.state == ProcessState.PRONTO)
                .min(readyOrder()).orElse(null);
    }

    /** Sorteia (uma única vez) o instante e a duração da E/S aleatória do processo. */
    private void armRandom(Pcb p, int t, StringBuilder ev) {
        if (!p.randomSyscall || p.randomFired) return;
        p.randomFired = true;
        List<Integer> candidates = new ArrayList<>();
        for (int at = p.cpuUsed + 1; at < p.burst; at++) {
            final int a = at;
            if (p.syscalls.stream().noneMatch(s -> s.atMs() == a)) candidates.add(at);
        }
        if (candidates.isEmpty()) return;
        int at = candidates.get(rnd.nextInt(candidates.size()));
        int dur = 1 + rnd.nextInt(3);
        p.syscalls.add(new Syscall("random_io", at, dur));
        p.syscalls.sort(Comparator.comparingInt(Syscall::atMs));
        p.nextSyscall = 0;
        while (p.nextSyscall < p.syscalls.size() && p.syscalls.get(p.nextSyscall).atMs() <= p.cpuUsed) p.nextSyscall++;
        ev.append(String.format("[%dms] Evento aleatório: PID %d (%s) terá E/S aos %dms de CPU (duração %dms).%n",
                t, p.pid, p.name, at, dur));
    }

    private String initialQueues() {
        List<Pcb> ready = new ArrayList<>();
        for (Pcb p : pm.table.values()) if (p.state == ProcessState.PRONTO) ready.add(p);
        ready.sort(readyOrder());
        StringBuilder sb = new StringBuilder(String.format("Fila de Pronto Inicial:%n"));
        if (ready.isEmpty())
            return sb.append(String.format("- (vazia: aguardando chegadas ou desbloqueios)%n")).toString();
        Map<Integer, List<String>> groups = new TreeMap<>();
        for (Pcb p : ready)
            groups.computeIfAbsent(key(p), k -> new ArrayList<>())
                    .add(String.format("PID %d (Burst %dms)", p.pid, p.remaining));
        groups.forEach((k, v) -> sb.append(String.format("- Prioridade %s : %s%n",
                priorityMode ? ProcessManager.priorityLabel(k) : "única (RR)", v)));
        return sb.toString();
    }

    private String seg(int a, int b, Pcb p, String reason) {
        return String.format("[%dms - %dms] Executando PID %d (%s) | %s%n", a, b, p.pid, p.name, reason);
    }

    private static String row(int[] w, String... c) {
        StringBuilder sb = new StringBuilder("|");
        for (int i = 0; i < w.length; i++)
            sb.append(String.format(" %" + (i == 0 ? "-" : "") + w[i] + "s |", c[i]));
        return sb.append(System.lineSeparator()).toString();
    }

    private static String border(int[] w) {
        StringBuilder sb = new StringBuilder("+");
        for (int x : w) sb.append("-".repeat(x + 2)).append("+");
        return sb.append(System.lineSeparator()).toString();
    }

    /** Faz a referência de memória do ms atual (só processos normais). */
    private void referencePage(Pcb p, int t) {
        lastRef = null;
        if (p.critical) return;
        int pages = mem.paged().pagesOf(p.pid);
        if (pages <= 0) return;
        int page = (p.refs != null && p.refs.length > 0)
                ? p.refs[p.refIndex++ % p.refs.length]
                : pageRnd.nextInt(pages);
        PagedMemory.RefResult r = mem.paged().reference(p.pid, page, t + 1);
        if (r == null) return;
        lastRef = r;
        p.memRefs++;
        if (r.hit()) refHits++; else { refFaults++; p.memFaults++; }
        String state = r.hit() ? "HIT" : (r.swapIn() ? "PAGE FAULT (SWAP-IN)" : "PAGE FAULT (NEW)");
        frameRows.put(r.frame(), new String[]{
                String.format("Moldura %02d", r.frame()),
                "PID " + r.pid() + " / P" + r.page(),
                state,
                "t = " + r.timeMs() + " ms"});
    }

    /** Texto da última referência, no formato do Exemplo 5.2. */
    private String describeRef() {
        PagedMemory.RefResult r = lastRef;
        if (r == null) return "";
        String label = mem.paged().algorithm().label;
        boolean lru = label.equals("LRU");
        String hist = lru
                ? String.format("Histórico LRU: Pág %02d atualizada (t=%dms)", r.page(), r.timeMs())
                : String.format("Referência registrada (%s): Pág %02d (t=%dms)", label, r.page(), r.timeMs());
        StringBuilder sb = new StringBuilder();
        if (r.hit()) {
            sb.append(String.format("CPU acessa: Página Lógica %02d -> [RAM: Moldura %02d - HIT] | %s%n",
                    r.page(), r.frame(), hist));
            return sb.toString();
        }
        sb.append(String.format("CPU acessa: Página Lógica %02d -> [PAGE FAULT!]%n", r.page()));
        if (r.evicted()) {
            String idle = r.victimIdleMs() >= 0
                    ? (lru ? "não usada há " : "última referência há ") + r.victimIdleMs() + "ms"
                    : "carregada antes da simulação, sem tempo registrado";
            sb.append(String.format("Substituição %s: Página Lógica %d do PID %d (%s) (%s) removida para o Swap.%n",
                    label, r.victimPage(), r.victimPid(), r.victimName(), idle));
        } else {
            sb.append(String.format("Moldura livre disponível: não foi preciso substituir.%n"));
        }
        sb.append(r.swapIn()
                ? String.format("Página Lógica %02d trazida do Swap (Disco) e alocada na Moldura %02d.%n", r.page(), r.frame())
                : String.format("Página Lógica %02d alocada na Moldura %02d.%n", r.page(), r.frame()));
        sb.append(hist).append(System.lineSeparator());
        return sb.toString();
    }

    /** Tabela resumo das molduras tocadas desde o início do comando. */
    private String frameSummary() {
        if (frameRows.isEmpty()) return "";
        int[] w = {15, 14, 20, 19};
        StringBuilder sb = new StringBuilder(String.format("%n[RESUMO DA GERÊNCIA DE MEMÓRIA (RAM DINÂMICA)]%n"));
        sb.append(border(w));
        sb.append(rowLeft(w, "Moldura RAM (F)", "Processo/Pág", "Estado de Acesso", "Último Acesso (LRU)"));
        sb.append(border(w));
        for (String[] r : frameRows.values()) sb.append(rowLeft(w, r));
        sb.append(border(w));
        sb.append(String.format("RAM dinâmica: %d de %d molduras ocupadas | Algoritmo: %s%n",
                mem.paged().usedFrames(), mem.paged().totalFrames(), mem.paged().algorithm().label));
        for (Pcb p : pm.table.values())
            if (p.memRefs > 0)
                sb.append(String.format("PID %d (%s): %d referência(s), %d page fault(s)%n",
                        p.pid, p.name, p.memRefs, p.memFaults));
        return sb.toString();
    }

    private static String rowLeft(int[] w, String... c) {
        StringBuilder sb = new StringBuilder("|");
        for (int i = 0; i < w.length; i++) sb.append(String.format(" %-" + w[i] + "s |", c[i]));
        return sb.append(System.lineSeparator()).toString();
    }
}
