package sosimulator.io;

import java.util.ArrayList;
import java.util.List;

public class FcfsScheduler implements DiskScheduler{
    public String name() { return "FCFS (First Come First Served)"; }

    public ScheduleResult schedule(int head, List<Integer> requests, int maxTrack) {
        List<Integer> path = new ArrayList<>();
        path.add(head);
        path.addAll(requests);
        return ScheduleResult.fromPath(name(), path);
    }
}
