package sosimulator.sec;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class AuditLog {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final List<String> entries = new ArrayList<>();

    public void log(String message) {
        entries.add("[" + LocalDateTime.now().format(FMT) + "] " + message);
    }

    public String render() {
        if (entries.isEmpty()) return "(log vazio)\n";
        return String.join(System.lineSeparator(), entries) + System.lineSeparator();
    }
}
