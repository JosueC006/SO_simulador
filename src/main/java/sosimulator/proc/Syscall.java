package sosimulator.proc;

/** atMs = tempo de CPU do processo em que a syscall dispara; durationMs = tempo bloqueado. */
public record Syscall(String name, int atMs, int durationMs) {
    public boolean isDisk() { return name.equals("read_disk") || name.equals("write_disk"); }
}
