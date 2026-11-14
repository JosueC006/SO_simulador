package sosimulator.sec;

public class AccessController {
    private final SecurityContext sec;

    public AccessController(SecurityContext sec) { this.sec = sec; }

    public boolean isAllowed(User u, String owner, String group, int mode, Action action) {
        if (sec.session().isKernel()) return true;                    // root ignora a ACL
        int shift = u.getName().equals(owner) ? 6                     // proprietário
                : u.getGroups().contains(group) ? 3                 // grupo
                  : 0;                                                // outros
        return ((mode >> shift) & action.bit) != 0;
    }

    /** Lança AccessDeniedException (com o quadro do Exemplo 3.1) se não for permitido. */
    public void check(String path, String owner, String group, int mode, Action action) {
        User u = sec.session().user();
        if (u == null) throw new SecurityException("Sem sessão ativa");
        if (isAllowed(u, owner, group, mode, action)) return;

        sec.audit().log(String.format("ACESSO NEGADO: '%s' tentou %s em '%s' (%s)",
                u.getName(), action.label.toUpperCase(), path, Permissions.toSymbolic(mode)));

        throw new AccessDeniedException(String.format(
                "[SISTEMA DE SEGURANÇA - VERIFICAÇÃO DE ACL]%n"
                        + "Objeto      : %s%n"
                        + "Proprietário: %s (Grupo: %s)%n"
                        + "Permissões  : %s (%s)%n"
                        + "Ação Pedida : %s por '%s' (Grupo: %s)%n%n"
                        + "[NEGADO]: O usuário '%s' não possui permissão de %s no objeto '%s'.%n"
                        + "Tentativa não autorizada registrada nos logs do sistema.",
                path, owner, group,
                Permissions.toSymbolic(mode), Permissions.toOctal(mode),
                action.label.toUpperCase(), u.getName(), u.primaryGroup(),
                u.getName(), action.label, path));
    }
}
