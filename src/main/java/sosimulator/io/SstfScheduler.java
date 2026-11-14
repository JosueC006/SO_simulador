package sosimulator.io;

import java.util.ArrayList;
import java.util.List;

public class SstfScheduler implements DiskScheduler{

    public String name() { return "SSTF (Shortest Seek Time First)"; }

    public ScheduleResult schedule(int head, List<Integer> requests, int maxTrack) {
        List<Integer> pending = new ArrayList<>(requests);
        List<Integer> path = new ArrayList<>();
        path.add(head);
        int current = head;
        while (!pending.isEmpty()) {
            int best = 0;
            for (int i = 1; i < pending.size(); i++)
                if (Math.abs(pending.get(i) - current) < Math.abs(pending.get(best) - current))
                    best = i;
            current = pending.remove(best);
            path.add(current);
        }
        return ScheduleResult.fromPath(name(), path);
    }
}
