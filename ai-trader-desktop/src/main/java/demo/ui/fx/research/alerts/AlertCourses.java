package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;

/** The closes of the last weeks for the small lines in the list: one venue after the other, once a day. For the JavaFX thread. */
final class AlertCourses {
    private static final int DAYS = 60;
    /** What could not be had is asked for again after this. */
    private static final Duration AGAIN = Duration.ofMinutes(2);

    private record Read(LocalDate day, Instant at, List<Double> closes) {
    }

    private final DesktopContext context;
    private final Clock clock;
    private final Runnable changed;
    private final Map<ListingId, Read> read = new HashMap<>();
    private final Deque<Listing> wanted = new ArrayDeque<>();
    private boolean loading;
    private boolean closed;

    /** @param changed called when another course has come */
    AlertCourses(DesktopContext context, Clock clock, Runnable changed) {
        this.context = context;
        this.clock = clock;
        this.changed = changed;
    }

    /** The closes, the oldest first; empty until they are there, and then {@code changed} is called. */
    List<Double> of(Listing listing) {
        if (listing == null) return List.of();
        Read known = read.get(listing.id());
        boolean good = known != null && (!known.closes.isEmpty() && known.day.equals(LocalDate.now(clock))
                || Duration.between(known.at, clock.instant()).compareTo(AGAIN) < 0);
        if (!good && !closed && wanted.stream().noneMatch(asked -> asked.id().equals(listing.id()))) {
            wanted.add(listing);
            next();
        }
        return known == null ? List.of() : known.closes;
    }

    private void next() {
        if (loading || closed || wanted.isEmpty()) return;
        loading = true;
        Listing listing = wanted.peek();
        try {
            context.worker().execute(() -> {
                List<Double> closes = load(listing);
                Platform.runLater(() -> {
                    loading = false;
                    wanted.remove(listing);
                    // An answer that failed does not take away what was there yesterday.
                    Read before = read.get(listing.id());
                    read.put(listing.id(), new Read(closes.isEmpty() && before != null ? before.day : LocalDate.now(clock), clock.instant(),
                            closes.isEmpty() && before != null ? before.closes : closes));
                    if (closed) return;
                    if (!closes.isEmpty()) changed.run();
                    next();
                });
            });
        } catch (RejectedExecutionException ending) {
            closed = true;
        }
    }

    private List<Double> load(Listing listing) {
        try {
            return context.overview().history(listing, new HistoryRequest(LocalDate.now(clock).minusDays(DAYS), AggregationPeriod.ONE_DAY))
                    .candles().stream().map(Candle::close).map(Number::doubleValue).toList();
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    void close() {
        closed = true;
        wanted.clear();
    }
}
