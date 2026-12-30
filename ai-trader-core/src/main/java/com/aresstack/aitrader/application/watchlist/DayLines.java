package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.chart.ChartSpan;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The course of the last trading day for the small lines of a watchlist, as in a chart of one day: it stays until the new
 * day has prices and then begins anew with them. Its beginning is read once in the background, afterwards the prices the
 * list gets anyway go on with it.
 */
public final class DayLines implements AutoCloseable {
    /** Reads candles; blocking. */
    @FunctionalInterface
    public interface Source {
        List<Candle> candles(Listing listing, HistoryRequest request);
    }

    /**
     * The course as it is drawn.
     *
     * @param day    the trading day it shows
     * @param places where in the day each price stands: 0 at its first price, 1 at its end
     */
    public record Line(LocalDate day, List<Double> places, List<BigDecimal> prices) {
        public Line {
            places = List.copyOf(places);
            prices = List.copyOf(prices);
        }
    }

    private static final AggregationPeriod STEP = AggregationPeriod.FIVE_MINUTES;

    private final Source source;
    private final Clock clock;
    private final ReadingQueue<Listing> queue;
    private final Map<String, Course> courses = new ConcurrentHashMap<>();
    private final List<Consumer<ListingId>> listeners = new CopyOnWriteArrayList<>();

    public DayLines(Source source, Clock clock, Executor worker, Duration pause) {
        this.source = source;
        this.clock = clock;
        queue = new ReadingQueue<>(this::read, listing -> listing.id().value(), worker, clock, pause, () -> { });
    }

    public Optional<Line> of(Listing listing) {
        Course course = courses.get(listing.id().value());
        return course == null ? Optional.empty() : course.line();
    }

    /** These values are looked at with the line of the day: read what is missing or of an earlier day. */
    public void want(Collection<Listing> listings) {
        Instant now = clock.instant();
        List<Listing> missing = new ArrayList<>();
        for (Listing listing : listings) {
            Course course = courses.get(listing.id().value());
            boolean current = course != null && !course.interrupted && course.asked.equals(VenueHours.of(null, listing).dayAt(now));
            if (!current && !queue.pending(listing)) missing.add(listing);
        }
        queue.want(missing);
    }

    /** A price the list has got; it moves the end of the line. */
    public void price(Listing listing, BigDecimal price, Instant time) {
        Course course = courses.get(listing.id().value());
        if (course != null && price != null && time != null) course.goOn(price, time);
    }

    private boolean read(Listing listing) {
        Instant now = clock.instant();
        VenueHours hours = VenueHours.of(null, listing);
        List<Candle> candles = ChartSpan.loadCurve(ChartRange.TODAY, STEP, hours, now,
                request -> new HistoricalDataSnapshot(listing, STEP, priced(source.candles(listing, request)), null, null)).candles();
        if (candles.isEmpty()) return false;
        courses.put(listing.id().value(), new Course(hours, hours.dayAt(now), candles));
        listeners.forEach(listener -> listener.accept(listing.id()));
        return true;
    }

    private static List<Candle> priced(List<Candle> candles) {
        return candles.stream().filter(candle -> candle.time() != null && candle.close() != null && candle.close().signum() > 0).toList();
    }

    /** Told on the worker when the beginning of a line has arrived. */
    public Subscription onChange(Consumer<ListingId> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public void online(boolean connected) {
        // What happened without a connection is missing in every line; it is read anew when it is looked at again.
        if (!connected) courses.values().forEach(course -> course.interrupted = true);
        queue.online(connected);
    }

    @Override public void close() {
        queue.close();
        listeners.clear();
    }

    /** One line that still grows. */
    private static final class Course {
        private final LocalDate asked;
        private final VenueHours hours;
        private LocalDate day;
        private final List<Instant> times = new ArrayList<>();
        private final List<BigDecimal> prices = new ArrayList<>();
        /** The first price of the next day; a line needs two, so the old one stays until the second. */
        private BigDecimal opening;
        private Instant openedAt;
        private volatile boolean interrupted;

        Course(VenueHours hours, LocalDate asked, List<Candle> candles) {
            this.hours = hours;
            this.asked = asked;
            this.day = hours.dateOf(candles.getLast().time());
            for (Candle candle : candles) {
                times.add(candle.time());
                prices.add(candle.close());
            }
        }

        synchronized void goOn(BigDecimal price, Instant time) {
            Instant last = times.getLast();
            if (time.isBefore(last)) return;
            LocalDate date = hours.dateOf(time);
            if (date.isAfter(day)) {
                if (openedAt == null || date.isAfter(hours.dateOf(openedAt))) {
                    openedAt = time;
                    opening = price;
                    return;
                }
                if (!time.isAfter(openedAt)) return;
                day = date;
                times.clear();
                prices.clear();
                times.add(openedAt);
                prices.add(opening);
                openedAt = null;
                opening = null;
                times.add(time);
                prices.add(price);
                return;
            }
            // The opening stays where it is; from the second price on, each five minutes have one that moves.
            if (times.size() > 1 && Duration.between(last, time).compareTo(STEP.length()) < 0) {
                prices.set(prices.size() - 1, price);
            } else {
                times.add(time);
                prices.add(price);
            }
        }

        synchronized Optional<Line> line() {
            Instant begin = times.getFirst();
            Instant end = hours.known() ? hours.endOf(day) : times.getLast();
            if (times.getLast().isAfter(end)) end = times.getLast();
            double span = Math.max(1, Duration.between(begin, end).toMillis());
            List<Double> places = times.stream().map(time -> Duration.between(begin, time).toMillis() / span).toList();
            return Optional.of(new Line(day, places, prices));
        }
    }
}
