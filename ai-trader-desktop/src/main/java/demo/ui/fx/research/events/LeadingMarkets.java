package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.MarketReactions;
import com.aresstack.aitrader.application.research.history.DailyBar;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Daily prices of the markets the user looks at after an economic figure: Dow, Dax and the dollar. Read in the
 * background when they are first wanted and again after an hour.
 */
final class LeadingMarkets {
    static final String DOW_ISIN = "US2605661048";
    static final String DAX_ISIN = "DE0008469008";
    /** The spot rate as German sources number it: euros in dollars. */
    static final String EURO_ISIN = "EU0009652759";
    /** Nine months: enough for the last times of a quarterly figure. */
    static final int SESSIONS = 190;
    private static final Duration FRESH = Duration.ofHours(1);
    private static final Duration RETRY = Duration.ofMinutes(5);
    private static final LocalTime NEW_YORK_CLOSE = LocalTime.of(22, 0);
    private static final LocalTime XETRA_CLOSE = LocalTime.of(17, 30);

    /** Daily bars of an index or currency pair, oldest first; blocking, empty when there are none. */
    @FunctionalInterface
    interface Bars {
        List<DailyBar> of(String isin, String name, int sessions);
    }

    private final Bars bars;
    private final Executor worker;
    private final Clock clock;
    private final AtomicBoolean reading = new AtomicBoolean();
    private volatile List<MarketReactions.Market> markets = List.of();
    private volatile Instant readAt;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    LeadingMarkets(Bars bars, Executor worker, Clock clock) {
        this.bars = bars;
        this.worker = worker;
        this.clock = clock;
    }

    /** What is there now; asks for the rest in the background. Never blocks. */
    List<MarketReactions.Market> markets() {
        boolean complete = markets.size() == 3;
        if ((readAt == null || clock.instant().isAfter(readAt.plus(complete ? FRESH : RETRY))) && reading.compareAndSet(false, true)) {
            try {
                worker.execute(this::read);
            } catch (RuntimeException rejected) {
                reading.set(false);
            }
        }
        return markets;
    }

    /** Blocking, for callers that run in the background themselves. */
    List<MarketReactions.Market> read() {
        try {
            List<MarketReactions.Market> fresh = new ArrayList<>();
            add(fresh, "Dow Jones", DOW_ISIN, NEW_YORK_CLOSE, false);
            add(fresh, "DAX", DAX_ISIN, XETRA_CLOSE, false);
            // The pair counts dollars per euro; a stronger dollar means a falling number.
            add(fresh, "US-Dollar", EURO_ISIN, NEW_YORK_CLOSE, true);
            boolean news = !fresh.isEmpty();
            if (news) markets = List.copyOf(fresh);
            readAt = clock.instant();
            if (news) for (Runnable listener : listeners) listener.run();
        } finally {
            reading.set(false);
        }
        return markets;
    }

    private void add(List<MarketReactions.Market> fresh, String name, String isin, LocalTime close, boolean inverted) {
        try {
            List<DailyBar> read = bars.of(isin, name, SESSIONS);
            if (read != null && read.size() > 1) fresh.add(new MarketReactions.Market(name, close, inverted, read));
        } catch (RuntimeException unavailable) {
            // The other markets are shown without this one.
        }
    }

    void onChange(Runnable listener) {
        listeners.add(listener);
    }
}
