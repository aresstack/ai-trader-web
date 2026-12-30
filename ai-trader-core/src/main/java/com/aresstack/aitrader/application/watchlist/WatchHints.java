package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Collects the reasons why a watched value deserves a look from everybody who knows one: alarms, dates, news, prices, ideas.
 * Whoever has something to say registers a {@link Source}; the lists show the most urgent hint of each value.
 *
 * <pre>{@code
 * setup.services().find(WatchHints.class).ifPresent(hints -> hints.register(new WatchHints.Source() {
 *     public List<WatchHint> hints(Watched value) {
 *         return board.has(value.key()) ? List.of(new WatchHint(WatchHint.LOOK, Symbol.IDEA, "Kaufidee", why, open)) : List.of();
 *     }
 * }));
 * }</pre>
 */
public final class WatchHints {
    /** Somebody who knows something about watched values. */
    public interface Source {
        /**
         * What there is to say about a value; empty most of the time. Called for every value on screen, often and on the UI
         * thread: it answers from memory and never waits. Whatever has to be fetched is fetched after {@link #follow}.
         */
        List<WatchHint> hints(Watched value);

        /** The values that are on a list at the moment, each once; called whenever they change. Returns at once. */
        default void follow(List<WatchlistEntry> entries) {
        }

        /** Told, on any thread, when the answers may have changed for another reason than a new price. */
        default Subscription onChange(Runnable changed) {
            return () -> { };
        }
    }

    private record Joined(Source source, Subscription changes) {
    }

    private final List<Joined> sources = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Map<Object, List<WatchlistEntry>> followed = new LinkedHashMap<>();

    /** Take part from now on; closing the subscription takes the hints of this source back. */
    public Subscription register(Source source) {
        Joined joined = new Joined(source, source.onChange(this::changed));
        sources.add(joined);
        tell(source, union());
        changed();
        return () -> {
            if (!sources.remove(joined)) return;
            joined.changes().close();
            changed();
        };
    }

    /** Everything there is to say about a value, the most urgent first. */
    public List<WatchHint> of(Watched value) {
        List<WatchHint> found = new ArrayList<>();
        for (Joined joined : sources) {
            try {
                List<WatchHint> hints = joined.source().hints(value);
                if (hints != null) found.addAll(hints);
            } catch (RuntimeException broken) {
                // One source with a mistake must not take the hints of all others away.
                report(joined.source(), broken);
            }
        }
        found.sort(Comparator.reverseOrder());
        return List.copyOf(found);
    }

    /**
     * The values a window shows at the moment; an empty list when it closes.
     *
     * @param window tells the windows apart, so two of them can show different lists
     */
    public void follow(Object window, Collection<WatchlistEntry> entries) {
        List<WatchlistEntry> all;
        synchronized (followed) {
            if (entries.isEmpty()) followed.remove(window);
            else followed.put(window, List.copyOf(entries));
            all = union();
        }
        for (Joined joined : sources) tell(joined.source(), all);
    }

    private void tell(Source source, List<WatchlistEntry> entries) {
        try {
            source.follow(entries);
        } catch (RuntimeException broken) {
            report(source, broken);
        }
    }

    private List<WatchlistEntry> union() {
        Map<String, WatchlistEntry> all = new LinkedHashMap<>();
        synchronized (followed) {
            for (List<WatchlistEntry> entries : followed.values()) {
                for (WatchlistEntry entry : entries) all.putIfAbsent(entry.listing().id().value(), entry);
            }
        }
        return List.copyOf(all.values());
    }

    /** Told, on any thread, when hints may have changed. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }

    private final java.util.Set<Class<?>> reported = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private void report(Source source, RuntimeException broken) {
        if (!reported.add(source.getClass())) return;
        System.getLogger(WatchHints.class.getName()).log(System.Logger.Level.WARNING, "Hints of " + source.getClass().getName() + " failed", broken);
    }
}
