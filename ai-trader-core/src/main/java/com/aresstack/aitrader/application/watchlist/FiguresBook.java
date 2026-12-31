package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The daily figures of every watched listing. It answers at once with what it has; what is missing or no longer fresh is read
 * in the background, the values on screen first. Everything is kept on disk, so a list is filled right after the start, long
 * before the login.
 */
public final class FiguresBook implements AutoCloseable {
    /** Reads the daily prices of a listing from a day on, oldest first; blocking. */
    @FunctionalInterface
    public interface Source {
        List<DailyBar> bars(Listing listing, LocalDate from);
    }

    /** Looks for chart patterns completed on the newest days. */
    @FunctionalInterface
    public interface Spotter {
        List<WatchFigures.Pattern> spot(List<DailyBar> bars);

        static Spotter none() {
            return bars -> List.of();
        }
    }

    /** Keeps the figures between two runs of the program, by the id of their listing. */
    public interface Store {
        Map<String, WatchFigures> load();

        void save(Map<String, WatchFigures> figures);

        static Store inMemory() {
            return new Store() {
                @Override public Map<String, WatchFigures> load() {
                    return Map.of();
                }

                @Override public void save(Map<String, WatchFigures> figures) {
                }
            };
        }
    }

    /** 52 weeks and a few days, so the first of them is not a holiday. */
    private static final int DAYS = 372;
    /** The closing auction reaches the daily prices a little after the bell. */
    private static final Duration SETTLING = Duration.ofMinutes(20);
    /** More listings than any set of watchlists has; the ones read longest ago go first. */
    private static final int KEPT = 1500;
    private static final int SAVE_AFTER = 40;

    private final Source source;
    private final Spotter spotter;
    private final Store store;
    private final Clock clock;
    private final ReadingQueue<Listing> queue;
    private final Executor worker;
    private final Map<String, WatchFigures> known = new ConcurrentHashMap<>();
    private final List<Consumer<ListingId>> listeners = new CopyOnWriteArrayList<>();
    /** What was asked for before the figures of the last run were read; null once they are. */
    private Map<ListingId, Listing> early = new LinkedHashMap<>();
    private boolean loading;
    private int unsaved;

    public FiguresBook(Source source, Spotter spotter, Store store, Clock clock, Executor worker, Duration pause) {
        this.source = source;
        this.spotter = spotter == null ? Spotter.none() : spotter;
        this.store = store;
        this.clock = clock;
        this.worker = worker;
        queue = new ReadingQueue<>(this::read, listing -> listing.id().value(), worker, clock, pause, this::save);
    }

    /** What is known at the moment, however old it is. */
    public Optional<WatchFigures> of(Listing listing) {
        return Optional.ofNullable(known.get(listing.id().value()));
    }

    /** These values are looked at: read what is missing or not up to date. Returns at once. */
    public void want(Collection<Listing> listings) {
        if (listings.isEmpty() || waitForTheLastRun(listings)) return;
        Instant now = clock.instant();
        List<Listing> stale = new ArrayList<>();
        for (Listing listing : listings) {
            WatchFigures figures = known.get(listing.id().value());
            if ((figures == null || !fresh(listing, figures, now)) && !queue.pending(listing)) stale.add(listing);
        }
        queue.want(stale);
    }

    /** Whether something about one of these values is on its way, so that waiting for it makes sense while there is a connection. */
    public boolean coming(Collection<Listing> listings) {
        synchronized (this) {
            if (early != null) return loading;
        }
        return listings.stream().anyMatch(queue::pending);
    }

    /** Before the figures of the last run are here nobody can say what is missing; they are read once, by the first question. */
    private boolean waitForTheLastRun(Collection<Listing> listings) {
        synchronized (this) {
            if (early == null) return false;
            listings.forEach(listing -> early.put(listing.id(), listing));
            if (loading) return true;
            loading = true;
        }
        try {
            worker.execute(this::load);
        } catch (RuntimeException refused) {
            // The program is closing.
        }
        return true;
    }

    private void load() {
        try {
            store.load().forEach(known::putIfAbsent);
        } catch (RuntimeException unreadable) {
            // Everything is read anew.
        }
        Collection<Listing> wanted;
        synchronized (this) {
            wanted = early.values();
            early = null;
        }
        for (Listing listing : wanted) {
            if (known.containsKey(listing.id().value())) listeners.forEach(listener -> listener.accept(listing.id()));
        }
        want(wanted);
    }

    /** Figures of a running day hold until its end, those of a finished one until the next begins. */
    static boolean fresh(Listing listing, WatchFigures figures, Instant now) {
        VenueHours hours = VenueHours.of(null, listing);
        LocalDate day = hours.dayAt(now);
        Instant since = hours.running(now) ? hours.startOf(day) : hours.endOf(day).plus(SETTLING);
        // Between the bell and the last prices of the day nothing newer can be had.
        return !figures.readAt().isBefore(since) || since.isAfter(now) && !figures.readAt().isBefore(hours.startOf(day));
    }

    private boolean read(Listing listing) {
        Instant now = clock.instant();
        VenueHours hours = VenueHours.of(null, listing);
        LocalDate today = hours.dateOf(now);
        List<DailyBar> bars = source.bars(listing, today.minusDays(DAYS));
        // A day that still runs has no final shape: its candle may look quite different at the bell.
        boolean open = !bars.isEmpty() && bars.getLast().session().equals(today) && now.isBefore(hours.endOf(today));
        Optional<WatchFigures> figures = WatchFigures.of(bars, spotter.spot(open ? bars.subList(0, bars.size() - 1) : bars), now);
        if (figures.isEmpty()) return false;
        known.put(listing.id().value(), figures.get());
        synchronized (this) {
            unsaved++;
        }
        listeners.forEach(listener -> listener.accept(listing.id()));
        if (unsaved >= SAVE_AFTER) save();
        return true;
    }

    private void save() {
        Map<String, WatchFigures> all;
        synchronized (this) {
            if (unsaved == 0) return;
            unsaved = 0;
            all = new LinkedHashMap<>(known);
        }
        if (all.size() > KEPT) {
            all.entrySet().stream().sorted(java.util.Comparator.comparing(entry -> entry.getValue().readAt()))
                    .limit(all.size() - KEPT).map(Map.Entry::getKey).toList().forEach(all::remove);
        }
        try {
            store.save(all);
        } catch (RuntimeException unwritable) {
            // The figures stay in memory; the next ones are written again.
        }
    }

    /** Told on the worker whenever the figures of a listing have changed. */
    public Subscription onChange(Consumer<ListingId> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public void online(boolean connected) {
        queue.online(connected);
    }

    @Override public void close() {
        queue.close();
        save();
        listeners.clear();
    }
}
