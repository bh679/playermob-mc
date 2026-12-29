package games.brennan.playermob.entity.goal;

import java.util.HashMap;
import java.util.Map;

/** Things, by entity id, that a mob has given up on for a while. */
final class LeaveAlone {

    private final int ticks;
    private final Map<Integer, Integer> until = new HashMap<>();

    LeaveAlone(int ticks) {
        this.ticks = ticks;
    }

    void add(int id, int now) {
        until.values().removeIf(end -> end <= now);
        until.put(id, now + ticks);
    }

    boolean contains(int id, int now) {
        return until.getOrDefault(id, now) > now;
    }
}
