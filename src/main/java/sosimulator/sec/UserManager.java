package sosimulator.sec;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

public class UserManager {
    private final Map<String, User> users = new TreeMap<>();
    private final Set<String> groups = new TreeSet<>();

    public UserManager() {
        groups.add("admin");
        addUser("root", "root", "admin");   // senha padrão: troque se quiser
    }

    public void addGroup(String group) {
        validate(group);
        if (!groups.add(group)) throw new IllegalArgumentException("Grupo já existe: " + group);
    }

    public void addUser(String name, String password, String group) {
        validate(name);
        if (users.containsKey(name)) throw new IllegalArgumentException("Usuário já existe: " + name);
        if (!groups.contains(group)) throw new IllegalArgumentException("Grupo não existe: " + group);
        users.put(name, new User(name, password, group));
    }

    public void addToGroup(String user, String group) {
        User u = users.get(user);
        if (u == null) throw new IllegalArgumentException("Usuário não existe: " + user);
        if (!groups.contains(group)) throw new IllegalArgumentException("Grupo não existe: " + group);
        u.addGroup(group);
    }

    /** Devolve o usuário se nome e senha conferem; senão null. */
    public User authenticate(String name, String password) {
        User u = users.get(name);
        return (u != null && u.checkPassword(password)) ? u : null;
    }

    public User get(String name) { return users.get(name); }
    public boolean groupExists(String g) { return groups.contains(g); }

    public String list() {
        StringBuilder sb = new StringBuilder();
        for (User u : users.values())
            sb.append(String.format("%-10s grupos=%s%n", u.getName(), u.getGroups()));
        return sb.toString();
    }

    private void validate(String s) {
        if (!s.matches("[a-z_][a-z0-9_-]*"))
            throw new IllegalArgumentException("Nome inválido (use minúsculas, dígitos, _ ou -): " + s);
    }
}
