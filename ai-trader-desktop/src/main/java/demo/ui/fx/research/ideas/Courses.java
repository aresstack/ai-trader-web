package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;

import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/** The daily prices the window draws, read once per share in the background. JavaFX thread only. */
final class Courses {
    /** More than any picture here shows. */
    private static final int SESSIONS = 300;

    private final Function<IdeaSecurity, Optional<DailySeries>> source;
    private final Map<String, Optional<DailySeries>> known = new HashMap<>();
    private final Map<String, List<Consumer<DailySeries>>> waiting = new HashMap<>();
    private int round;

    Courses(Function<IdeaSecurity, Optional<DailySeries>> source) {
        this.source = source;
    }

    /** Hands the prices over, at once when they are known; {@code null} when there are none. */
    void ask(IdeaSecurity security, Consumer<DailySeries> then) {
        String key = security.key();
        Optional<DailySeries> there = known.get(key);
        if (there != null) {
            then.accept(there.orElse(null));
            return;
        }
        List<Consumer<DailySeries>> others = waiting.get(key);
        if (others != null) {
            others.add(then);
            return;
        }
        waiting.put(key, new ArrayList<>(List.of(then)));
        int asked = round;
        IdeasDesk.aside(() -> {
            Optional<DailySeries> read;
            try {
                read = source.apply(security).map(series -> series.newest(SESSIONS));
            } catch (RuntimeException unreadable) {
                read = Optional.empty();
            }
            Optional<DailySeries> found = read;
            IdeasDesk.ui(() -> {
                if (asked == round) known.put(key, found);
                List<Consumer<DailySeries>> askers = waiting.remove(key);
                if (askers != null) askers.forEach(asker -> asker.accept(found.orElse(null)));
            });
        });
    }

    /** There may be newer prices; the next question reads them. */
    void forget() {
        round++;
        known.clear();
    }
}
