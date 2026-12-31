package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.ReadingQueue;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Turns a security of which only a number is known, as in a depot or an idea, into an entry that can be shown: its name and
 * the venue its price comes from. What stands on a list of the user is taken from there. For everything else the broker is
 * asked in the background, one after the other, and the answer is kept, so such a list is there at once after the next start.
 */
public final class EntryFinder implements AutoCloseable {
    /** Asks the broker; blocking. */
    @FunctionalInterface
    public interface Source {
        /** Empty for a security the broker does not know or offers no venue for. */
        Optional<WatchlistEntry> find(InstrumentRef security);
    }

    /** What the broker has said, and when. */
    public record Found(WatchlistEntry entry, Instant at) {
    }

    /** Keeps the answers between two runs of the program, by the key of their security. */
    public interface Store {
        Map<String, Found> load();

        void save(Map<String, Found> found);

        static Store inMemory() {
            return new Store() {
                @Override public Map<String, Found> load() {
                    return Map.of();
                }

                @Override public void save(Map<String, Found> found) {
                }
            };
        }
    }

    /** After that time a venue may have come or gone; the old answer is shown until the new one is there. */
    private static final Duration HOLDS = Duration.ofDays(14);
    /** Nobody holds so much; the oldest answers go first. */
    private static final int KEPT = 400;

    private final Supplier<List<Watchlist>> lists;
    private final Source source;
    private final Store store;
    private final Clock clock;
    private final ReadingQueue<InstrumentRef> queue;
    private final Map<String, Found> known = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean unsaved;
    /** Whether something was not to be found since the listeners were told last. */
    private volatile boolean missed;

    /** @param lists the lists of the user; their entries need no search */
    public EntryFinder(Supplier<List<Watchlist>> lists, Source source, Store store, Clock clock, Executor worker, Duration pause) {
        this.lists = lists;
        this.source = source;
        this.store = store;
        this.clock = clock;
        queue = new ReadingQueue<>(this::read, InstrumentRef::key, worker, clock, pause, this::done);
        worker.execute(this::load);
    }

    private void load() {
        try {
            store.load().forEach(known::putIfAbsent);
        } catch (RuntimeException unreadable) {
            // Everything is asked anew.
        }
        if (!known.isEmpty()) listeners.forEach(Runnable::run);
    }

    /** The entry of a security as far as it is known, without a group; never waits. */
    public Optional<WatchlistEntry> of(InstrumentRef security) {
        return listed(security).or(() -> Optional.ofNullable(known.get(security.key())).map(Found::entry));
    }

    private Optional<WatchlistEntry> listed(InstrumentRef security) {
        for (Watchlist list : lists.get()) {
            for (WatchlistEntry entry : list.entries()) if (same(entry, security)) return Optional.of(entry.grouped() ? entry.withGroup("") : entry);
        }
        return Optional.empty();
    }

    /** Whether an entry is about that security, on whatever venue. */
    public static boolean same(WatchlistEntry entry, InstrumentRef security) {
        if (!entry.isin().isBlank() && !security.isin().isEmpty()) return entry.isin().strip().equalsIgnoreCase(security.isin());
        if (!security.instrumentId().isEmpty() && security.instrumentId().equalsIgnoreCase(entry.listing().instrumentId())) return true;
        return !security.wkn().isEmpty() && security.wkn().equalsIgnoreCase(entry.wkn().strip());
    }

    /** These are to be shown: ask for the ones not known yet, and again for old answers. Returns at once. */
    public void want(Collection<InstrumentRef> securities) {
        Instant now = clock.instant();
        queue.want(securities.stream().filter(security -> {
            if (queue.pending(security) || listed(security).isPresent()) return false;
            Found found = known.get(security.key());
            return found == null || Duration.between(found.at(), now).compareTo(HOLDS) > 0;
        }).toList());
    }

    /** Whether an answer about the security may still come. */
    public boolean searching(InstrumentRef security) {
        return of(security).isEmpty() && !queue.refused(security);
    }

    private boolean read(InstrumentRef security) {
        // What the last run knew may only just have been read.
        Found before = known.get(security.key());
        if (before != null && Duration.between(before.at(), clock.instant()).compareTo(HOLDS) <= 0) return true;
        missed = true;
        Optional<WatchlistEntry> entry = source.find(security);
        if (entry.isEmpty()) return false;
        known.put(security.key(), new Found(entry.get().withGroup(""), clock.instant()));
        unsaved = true;
        missed = false;
        listeners.forEach(Runnable::run);
        return true;
    }

    /** Nothing is left to ask for. Also a list that waits in vain has something to say, and only now it is known that it does. */
    private void done() {
        save();
        if (!missed) return;
        missed = false;
        listeners.forEach(Runnable::run);
    }

    private void save() {
        if (!unsaved) return;
        unsaved = false;
        while (known.size() > KEPT) {
            known.entrySet().stream().min(Map.Entry.comparingByValue(java.util.Comparator.comparing(Found::at))).map(Map.Entry::getKey).ifPresent(known::remove);
        }
        try {
            store.save(Map.copyOf(known));
        } catch (RuntimeException unwritable) {
            // The next run asks again.
        }
    }

    /** Without a connection nobody is asked; what was wanted then is asked for afterwards. */
    public void online(boolean connected) {
        queue.online(connected);
    }

    /** Told, on any thread, when an answer has come. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    @Override public void close() {
        queue.close();
    }
}
