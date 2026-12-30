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
    private final ListingQueue queue;
    private final Map<String, WatchFigures> known = new ConcurrentHashMap<>();
    private final List<Consumer<ListingId>> listeners = new CopyOnWriteArrayList<>();
    private int unsaved;

    public FiguresBook(Source source, Spotter spotter, Store store, Clock clock, Executor worker, Duration pause) {
        this.source = source;
        this.spotter = spotter == null ? Spotter.none() : spotter;
        this.store = store;
        this.clock = clock;
        queue = new ListingQueue(this::read, worker, clock, pause, this::save);
        known.putAll(store.load());
    }

    /** What is known at the moment, however old it is. */
    public Optional<WatchFigures> of(Listing listing) {
        return Optional.ofNullable(known.get(listing.id().value()));
    }

    /** These values are looked at: read what is missing or not up to date. Returns at once. */
    public void want(Collection<Listing> listings) {
        Instant now = clock.instant();
        List<Listing> stale = new ArrayList<>();
        for (Listing listing : listings) {
            WatchFigures figures = known.get(listing.id().value());
            if ((figures == null || !fresh(listing, figures, now)) && !queue.pending(listing)) stale.add(listing);
        }
        queue.want(stale);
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
        LocalDate today = VenueHours.of(null, listing).dateOf(now);
        List<DailyBar> bars = source.bars(listing, today.minusDays(DAYS));
        Optional<WatchFigures> figures = WatchFigures.of(bars, spotter.spot(bars), now);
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
