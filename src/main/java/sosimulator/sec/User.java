package sosimulator.sec;

import java.util.LinkedHashSet;
import java.util.Set;

public class User {
    private final String name;
    private final String salt;
    private final String passwordHash;
    private final Set<String> groups = new LinkedHashSet<>(); // o primeiro é o grupo principal

    public User(String name, String password, String primaryGroup) {
        this.name = name;
        this.salt = PasswordHasher.newSalt();
        this.passwordHash = PasswordHasher.hash(password, salt);
        this.groups.add(primaryGroup);
    }

    public String getName() { return name; }
    public String primaryGroup() { return groups.iterator().next(); }
    public Set<String> getGroups() { return groups; }
    public void addGroup(String g) { groups.add(g); }
    public boolean isRoot() { return name.equals("root"); }
    public boolean checkPassword(String password) {
        return PasswordHasher.verify(password, salt, passwordHash);
    }
    public String getSalt() { return salt; }
    public String getPasswordHash() { return passwordHash; }
}
