package sosimulator.io;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ScanScheduler implements DiskScheduler{

    public String name() { return "SCAN (Elevador)"; }

    public ScheduleResult schedule(int head, List<Integer> requests, int maxTrack) {
        List<Integer> up = new ArrayList<>(), down = new ArrayList<>();
        for (int r : requests) (r >= head ? up : down).add(r);
        Collections.sort(up);
        down.sort(Collections.reverseOrder());

        List<Integer> path = new ArrayList<>();
        path.add(head);
        path.addAll(up);
        if (!down.isEmpty()) {            // só vai até a borda se precisar inverter
            if (path.get(path.size() - 1) != maxTrack) path.add(maxTrack);
            path.addAll(down);
        }
        return ScheduleResult.fromPath(name(), path);
    }
}
