package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/** The securities the user has looked at, in whatever window, the last one first. It is kept between two runs of the program. */
public final class RecentlyViewed {
    /** Keeps the securities between two runs of the program, the last one first. */
    public interface Store {
        List<WatchlistEntry> load();

        void save(List<WatchlistEntry> entries);

        static Store inMemory() {
            return new Store() {
                @Override public List<WatchlistEntry> load() {
                    return List.of();
                }

                @Override public void save(List<WatchlistEntry> entries) {
                }
            };
        }
    }

    /** What one remembers having looked at; more would be a list to search in. */
    public static final int KEPT = 25;

    private final Store store;
    private final Executor worker;
    private final Object saving = new Object();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private List<WatchlistEntry> latest;

    public RecentlyViewed(Store store, Executor worker) {
        this.store = store;
        this.worker = worker;
        List<WatchlistEntry> before;
        try {
            before = store.load();
        } catch (RuntimeException unreadable) {
            before = List.of();
        }
        latest = List.copyOf(before);
    }

    public synchronized List<WatchlistEntry> latest() {
        return latest;
    }

    /** The user has looked at this security long enough to come back to it, on this venue. */
    public void viewed(Instrument instrument, Listing listing) {
        if (instrument == null || listing == null) return;
        WatchlistEntry entry = new WatchlistEntry(instrument.name(), listing, "", instrument.isin(), instrument.wkn());
        synchronized (this) {
            if (!latest.isEmpty() && same(latest.getFirst(), entry) && latest.getFirst().listing().equals(listing)) return;
            List<WatchlistEntry> next = new ArrayList<>();
            next.add(entry);
            for (WatchlistEntry known : latest) if (next.size() < KEPT && !same(known, entry)) next.add(known);
            latest = List.copyOf(next);
        }
        worker.execute(this::save);
        listeners.forEach(Runnable::run);
    }

    /** Whoever comes last writes what is true by then, so an older list never overtakes a newer one. */
    private void save() {
        synchronized (saving) {
            try {
                store.save(latest());
            } catch (RuntimeException unwritable) {
                // The list lasts until the end of this run.
            }
        }
    }

    /** The same security, whatever the venue; two warrants on one share are two. */
    private static boolean same(WatchlistEntry one, WatchlistEntry other) {
        return one.listing().instrumentId().equals(other.listing().instrumentId()) || Watched.key(one).equals(Watched.key(other));
    }

    /** Told, on any thread, when the user has looked at another security. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
