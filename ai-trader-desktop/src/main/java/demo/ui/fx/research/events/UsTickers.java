package demo.ui.fx.research.events;

import com.aresstack.aitrader.domain.Instrument;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * US tickers of securities: sources in New York write a ticker where a depot has an ISIN. The first question of a
 * run may read a long list or ask the authority for its current one, so it goes to the worker and the caller hears
 * later; after that every answer comes from memory.
 *
 * <p>A ticker proposed by the company's name counts here, too. It is taken for US securities with an unambiguous
 * name only, and a report shown for the wrong company costs a glance, a missing one can cost a position.
 */
final class UsTickers {
    /** An assignment by hand is seen after this time at the latest. */
    private static final Duration FRESH = Duration.ofSeconds(30);

    private record Known(Set<String> tickers, Instant at) {
    }

    private final Function<Instrument, Set<String>> lookup;
    private final Executor worker;
    private final Clock clock;
    private final AtomicBoolean warming = new AtomicBoolean();
    private volatile boolean ready;
    private final Map<String, Known> known = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** @param lookup may block the first time it is asked and may fail */
    UsTickers(Function<Instrument, Set<String>> lookup, Executor worker, Clock clock) {
        this.lookup = lookup;
        this.worker = worker;
        this.clock = clock;
    }

    /** Never blocks; empty while the lists are still being read, an empty set when the security has no US ticker. */
    Optional<Set<String>> of(Instrument instrument) {
        if (instrument == null) return Optional.of(Set.of());
        if (!ready) {
            warm(instrument);
            // A worker that runs at once, as in a test, is through already.
            if (!ready) return Optional.empty();
        }
        String key = instrument.isin().isBlank() ? "id:" + instrument.id() : instrument.isin();
        Instant now = clock.instant();
        Known answer = known.get(key);
        if (answer == null || now.isAfter(answer.at().plus(FRESH))) {
            answer = new Known(ask(instrument), now);
            known.put(key, answer);
        }
        return Optional.of(answer.tickers());
    }

    private void warm(Instrument instrument) {
        if (!warming.compareAndSet(false, true)) return;
        try {
            worker.execute(() -> {
                ask(instrument);
                ready = true;
                for (Runnable listener : listeners) listener.run();
            });
        } catch (RuntimeException rejected) {
            warming.set(false);
        }
    }

    private Set<String> ask(Instrument instrument) {
        try {
            Set<String> tickers = lookup.apply(instrument);
            return tickers == null ? Set.of() : Set.copyOf(tickers);
        } catch (RuntimeException | LinkageError unavailable) {
            return Set.of();
        }
    }

    /** Called once, on the worker, when the lists are read. */
    void onReady(Runnable listener) {
        listeners.add(listener);
    }
}
