package sosimulator.sec;

public enum Action {
    LEITURA("leitura", 4),
    ESCRITA("escrita", 2),
    EXECUCAO("execução", 1);

    public final String label;
    public final int bit;

    Action(String label, int bit) { this.label = label; this.bit = bit; }
}
