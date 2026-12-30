package demo.ui.fx.world;

import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * The indexes' closes from the daily history the research features share. It keeps what it read on disk, so the
 * globe is coloured right after the start, before the broker is connected, and only the newest days are read
 * again afterwards. The advisors' world tools read the same closes.
 *
 * <p>An index the broker cannot tell anything about is asked for less and less often, so that a handful of such
 * indexes does not keep the connection busy every few minutes; the log names each of them once with the reason.
 */
public final class HistoryWorldMarkets implements WorldMarketSource {
    /**
     * An index has no home venue to prefer; the listing the application prefers anyway is read. The id is the
     * folder the series are kept in.
     */
    static final HomeMarket INDEXES = new HomeMarket("index", "Leitindizes", "", List.of(), List.of(), ZoneId.of("Europe/Berlin"));
    private static final Logger LOG = Logger.getLogger(HistoryWorldMarkets.class.getName());
    private static final Duration FIRST_PAUSE = Duration.ofMinutes(4), LONGEST_PAUSE = Duration.ofHours(2);

    /** An index that could not be read: why, how often in a row, and when it is worth another question. */
    private record Refused(String reason, int times, Instant again) {
    }

    private final Supplier<Optional<DailyHistory>> history;
    private final Clock clock;
    private final Map<String, Refused> refused = new ConcurrentHashMap<>();

    public HistoryWorldMarkets(Supplier<Optional<DailyHistory>> history, Clock clock) {
        this.history = history;
        this.clock = clock;
    }

    @Override public Optional<WorldMarkets.Series> closes(LeadIndex index, int sessions) {
        DailyHistory shared = history.get().orElseThrow(() -> new IllegalStateException("Die gespeicherten Kurse stehen noch nicht bereit."));
        Refused before = refused.get(index.isin());
        if (before != null && clock.instant().isBefore(before.again())) {
            // What is stored is shown all the same; only the broker is left in peace.
            Optional<DailySeries> stored = shared.stored(index.isin(), INDEXES, sessions);
            if (stored.isPresent()) return stored.map(series -> closes(index, series));
            throw new IllegalStateException(before.reason());
        }
        try {
            Optional<DailySeries> series = shared.series(index.isin(), index.name(), INDEXES, sessions);
            refused.remove(index.isin());
            return series.map(found -> closes(index, found));
        } catch (RuntimeException failure) {
            String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
            int times = before == null ? 1 : before.times() + 1;
            Duration pause = FIRST_PAUSE.multipliedBy(1L << Math.min(5, times - 1));
            refused.put(index.isin(), new Refused(reason, times, clock.instant().plus(pause.compareTo(LONGEST_PAUSE) > 0 ? LONGEST_PAUSE : pause)));
            if (before == null || !before.reason().equals(reason)) {
                LOG.info("Weltlage: kein Kurs für " + index.name() + " (" + index.isin() + "): " + reason);
            }
            Optional<DailySeries> stored = shared.stored(index.isin(), INDEXES, sessions);
            if (stored.isPresent()) return stored.map(series -> closes(index, series));
            throw failure;
        }
    }

    private static WorldMarkets.Series closes(LeadIndex index, DailySeries series) {
        return new WorldMarkets.Series(index, series.listing().currency(),
                series.bars().stream().map(bar -> new WorldMarkets.DayClose(bar.session(), bar.close())).toList());
    }
}
