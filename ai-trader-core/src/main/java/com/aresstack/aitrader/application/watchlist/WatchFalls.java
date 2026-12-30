package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Stocks that have fallen, with the reason, as the pullback radar knows them. The radar only works while somebody looks at
 * its stocks, for every answer costs quotes and a search. What it has found explains a row in any list until the day is over.
 */
public final class WatchFalls {
    /** What a trader who holds for a few days looks at. */
    private static final PullbackSpan SPAN = PullbackSpan.WEEK;
    /** The radar reads quotes for so many of the largest falls. */
    private static final int LARGEST = 40;
    /** So many of them are worth a look; more would be a list to work through. */
    private static final int BEST = 8;

    private record Known(PullbackList list, List<Pullback> best, LocalDate day) {
    }

    private final PullbackRadar radar;
    private final Supplier<PullbackUniverse> universe;
    private final Clock clock;
    private final Executor worker;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Known known;

    /** @param universe the stocks worth a look at this time of day; asked again whenever something has arrived */
    public WatchFalls(PullbackRadar radar, Supplier<PullbackUniverse> universe, Clock clock, Executor worker) {
        this.radar = radar;
        this.universe = universe;
        this.clock = clock;
        this.worker = worker;
    }

    /** Somebody looks at the falls from now on. */
    public Subscription follow() {
        return new Following();
    }

    /** With the opening in New York other stocks are worth a look than before, so the radar is asked for those from then on. */
    private final class Following implements Subscription {
        private PullbackUniverse followed;
        private Subscription running = () -> { };
        private boolean closed;

        private Following() {
            begin(universe.get());
        }

        private void begin(PullbackUniverse next) {
            Subscription before;
            synchronized (this) {
                if (closed || next.equals(followed)) return;
                followed = next;
                before = running;
                running = () -> { };
            }
            before.close();
            Subscription started = radar.follow(next, SPAN, LARGEST, list -> arrived(next, list));
            synchronized (this) {
                if (!closed && next.equals(followed)) {
                    running = started;
                    return;
                }
            }
            started.close();
        }

        private void arrived(PullbackUniverse of, PullbackList list) {
            synchronized (this) {
                if (closed || !of.equals(followed)) return;
            }
            known = new Known(list, list.interesting(BEST), today());
            listeners.forEach(Runnable::run);
            PullbackUniverse now = universe.get();
            // The radar is telling us something right now; it is not the moment to turn away from it.
            if (!now.equals(of)) worker.execute(() -> begin(now));
        }

        @Override public void close() {
            Subscription last;
            synchronized (this) {
                closed = true;
                last = running;
            }
            last.close();
        }
    }

    private LocalDate today() {
        return clock.instant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private Optional<Known> latest() {
        return Optional.ofNullable(known).filter(last -> last.day().equals(today()));
    }

    /** Those worth a look, the most interesting first; empty as long as nobody has looked at the falls today. */
    public List<Pullback> best() {
        return latest().map(Known::best).orElse(List.of());
    }

    /** Whether the radar is still busy with the prices. */
    public boolean searching() {
        return latest().map(last -> last.list().rows().isEmpty() && !last.list().progress().settled()).orElse(true);
    }

    /** What is known about the fall of a watched stock when it is one of the {@link #best}. */
    public Optional<Pullback> of(WatchlistEntry entry) {
        String isin = entry.isin().strip();
        return isin.isEmpty() ? Optional.empty() : best().stream().filter(row -> isin.equalsIgnoreCase(row.isin())).findFirst();
    }

    /** Told, on any thread, whenever something has arrived. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
