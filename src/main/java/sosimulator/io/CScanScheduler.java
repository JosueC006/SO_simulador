package sosimulator.io;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CScanScheduler implements DiskScheduler{

    public String name() { return "C-SCAN (Circular)"; }

    public ScheduleResult schedule(int head, List<Integer> requests, int maxTrack) {
        List<Integer> up = new ArrayList<>(), low = new ArrayList<>();
        for (int r : requests) (r >= head ? up : low).add(r);
        Collections.sort(up);
        Collections.sort(low);

        List<Integer> path = new ArrayList<>();
        path.add(head);
        path.addAll(up);
        if (!low.isEmpty()) {
            if (path.get(path.size() - 1) != maxTrack) path.add(maxTrack);
            path.add(0);                  // retorno ao início (conta como movimento)
            path.addAll(low);
        }
        return ScheduleResult.fromPath(name(), path);
    }
}
