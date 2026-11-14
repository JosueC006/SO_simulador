package sosimulator.sec;

public class SecurityContext {
    private final UserManager users = new UserManager();
    private final Session session = new Session();
    private final AuditLog audit = new AuditLog();

    public UserManager users() { return users; }
    public Session session() { return session; }
    public AuditLog audit() { return audit; }

    public User login(String name, String password) {
        User u = users.authenticate(name, password);
        if (u == null) {
            audit.log("LOGIN FALHOU: usuário '" + name + "'");
            throw new SecurityException("Usuário ou senha inválidos");
        }
        session.login(u);
        audit.log("LOGIN OK: '" + name + "' em " + session.mode());
        return u;
    }

    public void logout() {
        if (session.isLoggedIn()) audit.log("LOGOUT: '" + session.user().getName() + "'");
        session.logout();
    }

    /** Operações críticas chamam isto antes de executar. */
    public void requireKernel(String operation) {
        if (!session.isKernel()) {
            String who = session.isLoggedIn() ? session.user().getName() : "(ninguém)";
            audit.log("NEGADO: '" + who + "' tentou '" + operation + "' sem privilégio de kernel");
            throw new SecurityException("Operação '" + operation + "' exige MODO_KERNEL (root)");
        }
    }
}
