package sosimulator.io;

import java.util.List;

public interface DiskScheduler {
    String name();
    /** head = trilha atual; maxTrack = última trilha do disco (ex.: 199). */
    ScheduleResult schedule(int head, List<Integer> requests, int maxTrack);
}
