package demo.ui.fx.notify;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which notices ring again because nobody confirmed them, and when: soon at first, then in growing distance, so
 * that an alarm nobody hears does not go on all evening like an alarm clock.
 */
final class Repeats {
    /** Minutes from one ring to the next; the last distance stays. */
    private static final int[] MINUTES = {1, 2, 5, 10, 20, 30};

    private record Waiting(Instant due, int rung) {
    }

    private final Map<String, Waiting> waiting = new LinkedHashMap<>();

    void add(String id, Instant now) {
        waiting.put(id, new Waiting(now.plus(distance(0)), 0));
    }

    void drop(String id) {
        waiting.remove(id);
    }

    boolean any() {
        return !waiting.isEmpty();
    }

    /** The ids whose time has come; each of them is then due again later. */
    List<String> due(Instant now) {
        List<String> due = new ArrayList<>();
        waiting.replaceAll((id, state) -> {
            if (now.isBefore(state.due())) return state;
            due.add(id);
            return new Waiting(now.plus(distance(state.rung() + 1)), state.rung() + 1);
        });
        return due;
    }

    private static Duration distance(int rung) {
        return Duration.ofMinutes(MINUTES[Math.min(rung, MINUTES.length - 1)]);
    }
}
