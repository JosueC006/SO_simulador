package sosimulator.sec;

public class Session {
    private User user;
    private ExecutionMode mode = ExecutionMode.MODO_USUARIO;

    public void login(User u) {
        this.user = u;
        this.mode = u.isRoot() ? ExecutionMode.MODO_KERNEL : ExecutionMode.MODO_USUARIO;
    }

    public void logout() { user = null; mode = ExecutionMode.MODO_USUARIO; }

    public boolean isLoggedIn() { return user != null; }
    public User user() { return user; }
    public ExecutionMode mode() { return mode; }
    public boolean isKernel() { return mode == ExecutionMode.MODO_KERNEL; }
}
