package sosimulator.proc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class Pcb {
    // ---- dados fixos ----
    final int pid;
    final String name;
    final boolean critical;
    final int priority;
    final int burst;
    final int arrival;
    final String owner;
    final List<Syscall> syscalls = new ArrayList<>();
    final boolean randomSyscall;
    final int[] refs;                 // null = páginas referenciadas aleatoriamente

    // ---- estado de execução (usado pelo motor no Bloco 2) ----
    ProcessState state = ProcessState.NOVO;
    int remaining, cpuUsed, waitTime, blockedTime, refIndex, nextSyscall;
    int finishTime = -1, firstRun = -1, wakeAt = -1;
    boolean randomFired, memoryReleased;
    int memRefs, memFaults;

    Pcb(int pid, String name, boolean critical, int priority, int burst, int arrival,
        String owner, List<Syscall> syscalls, boolean randomSyscall, int[] refs) {
        this.pid = pid; this.name = name; this.critical = critical;
        this.priority = priority; this.burst = burst; this.arrival = arrival;
        this.owner = owner; this.randomSyscall = randomSyscall; this.refs = refs;
        this.syscalls.addAll(syscalls);
        this.syscalls.sort(Comparator.comparingInt(Syscall::atMs));
        this.remaining = burst;
    }

    public int pid() { return pid; }
    public String name() { return name; }
    public ProcessState state() { return state; }
    public int priority() { return priority; }
    public boolean critical() { return critical; }
}
