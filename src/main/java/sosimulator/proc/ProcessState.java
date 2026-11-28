package sosimulator.proc;

public enum ProcessState {
    NOVO("NOVO"), PRONTO("PRONTO"), EXECUTANDO("EXECUTANDO"),
    BLOQUEADO("BLOQUEADO"), CONCLUIDO("CONCLUÍDO");

    public final String label;
    ProcessState(String label) { this.label = label; }
}
