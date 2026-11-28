package sosimulator.mem;

public class PageTableEntry {
    int frame = -1;          // -1 = fora da RAM
    long lastAccess = -1;    // usado pelo LRU (Bloco 3)
    boolean referenced;      // usado pela Segunda Chance (Bloco 3)
    boolean inSwap;          // true se foi enviada ao disco (Bloco 3)
    int lastMs = -1;     // instante (ms da simulação) do último acesso; -1 = nunca referenciada na simulação

    boolean present() { return frame >= 0; }
}
