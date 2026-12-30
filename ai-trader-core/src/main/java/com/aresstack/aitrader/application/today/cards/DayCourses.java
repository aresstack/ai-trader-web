package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.today.Kept;
import com.aresstack.aitrader.application.today.TodayLine.Course;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/** How a price ran through its trading day, or through the week, from the broker's candles and its latest price. */
public final class DayCourses {
    private static final AggregationPeriod STEP = AggregationPeriod.FIFTEEN_MINUTES;
    /** Reaches back over a long weekend to the last trading day and the close before it. */
    private static final Duration BACK = Duration.ofDays(5);
    private static final Duration DAY = Duration.ofHours(24);
    /** The closing auction and late corrections still belong to the day. */
    private static final Duration AFTER_CLOSE = Duration.ofMinutes(45);

    /** The change of a week: from the last close of the week before to the newest price. */
    public record Week(double change, Course course, LocalDate from, LocalDate to) {
    }

    private final MarketOverview market;
    private final Executor worker;
    private final LongSupplier nanos;
    private final java.util.function.Supplier<Instant> now;
    private final Map<ListingId, Kept<List<Candle>>> days = new ConcurrentHashMap<>();
    private final Map<ListingId, Kept<List<Candle>>> weeks = new ConcurrentHashMap<>();

    /** @param now the time of day the page tells; history is asked up to it */
    public DayCourses(MarketOverview market, Executor worker, LongSupplier nanos, java.util.function.Supplier<Instant> now) {
        this.market = Objects.requireNonNull(market, "market");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.nanos = Objects.requireNonNull(nanos, "nanos");
        this.now = Objects.requireNonNull(now, "now");
    }

    /** Whether the candles of this listing's day are still on their way. */
    public boolean dayPending(Listing listing) {
        return candles(listing).pending();
    }

    public boolean weekPending(Listing listing) {
        return daily(listing).pending();
    }

    /**
     * The course of the last trading day; empty without candles.
     *
     * @param calendar the hours the price is made in; null when it is made around the clock
     */
    public Optional<Course> day(Listing listing, TradingCalendar calendar, MarketDataSnapshot quote) {
        List<Candle> candles = candles(listing).get().orElse(List.of());
        return Optional.ofNullable(day(candles, STEP.length(), calendar, TodayQuotes.price(quote).orElse(null), TodayQuotes.time(quote).orElse(null),
                quote == null ? null : quote.previousClose().orElse(null), now.get()));
    }

    /** The week that is over, or the running one on a trading day. */
    public Optional<Week> week(Listing listing, MarketDataSnapshot quote) {
        List<Candle> candles = daily(listing).get().orElse(List.of());
        return week(candles, TodayQuotes.price(quote).orElse(null), TodayQuotes.time(quote).map(at -> at.atZone(TodayMoment.ZONE).toLocalDate()).orElse(null));
    }

    private Kept<List<Candle>> candles(Listing listing) {
        return days.computeIfAbsent(listing.id(), id -> new Kept<>(worker, nanos, Duration.ofMinutes(5), Duration.ofMinutes(1),
                () -> List.copyOf(market.history(listing, HistoryRequest.from(now.get().minus(BACK), TodayMoment.ZONE, STEP)).candles())));
    }

    private Kept<List<Candle>> daily(Listing listing) {
        return weeks.computeIfAbsent(listing.id(), id -> new Kept<>(worker, nanos, Duration.ofHours(3), Duration.ofMinutes(1),
                () -> List.copyOf(market.history(listing, new HistoryRequest(now.get().atZone(TodayMoment.ZONE).toLocalDate().minusDays(18),
                        AggregationPeriod.ONE_DAY)).candles())));
    }

    /** One price at one moment. */
    private record Point(Instant at, double price) {
    }

    static Course day(List<Candle> candles, Duration step, TradingCalendar calendar, BigDecimal live, Instant liveAt, BigDecimal previousClose, Instant now) {
        List<Candle> valid = candles.stream().filter(candle -> candle.time() != null && candle.close() != null && candle.close().signum() > 0
                && !candle.time().isAfter(now)).sorted(Comparator.comparing(Candle::time)).toList();
        if (valid.isEmpty()) return null;
        Instant newest = valid.get(valid.size() - 1).time();
        if (liveAt != null && !liveAt.isAfter(now) && liveAt.isAfter(newest)) newest = liveAt;
        Instant from;
        Instant to;
        if (calendar == null) {
            to = newest;
            from = newest.minus(DAY);
        } else {
            LocalDate day = lastSession(valid, liveAt, calendar, now);
            if (day == null) return null;
            from = day.atTime(calendar.sessionOpen(day)).atZone(calendar.zone()).toInstant();
            to = calendar.sessionEnd(day);
        }
        double span = Duration.between(from, to).toSeconds();
        List<Point> points = new ArrayList<>();
        Double before = null;
        for (Candle candle : valid) {
            if (candle.time().isBefore(from)) {
                before = candle.close().doubleValue();
                continue;
            }
            if (candle.time().isAfter(to.plus(AFTER_CLOSE))) break;
            if (points.isEmpty() && candle.open() != null && candle.open().signum() > 0) points.add(new Point(candle.time(), candle.open().doubleValue()));
            Instant end = candle.time().plus(step);
            // The close belongs to the end of its interval; the interval still running ends now.
            points.add(new Point(end.isAfter(now) ? now : end, candle.close().doubleValue()));
        }
        if (live != null && live.signum() > 0 && !points.isEmpty() && (liveAt == null || !liveAt.isBefore(from))) {
            Instant at = liveAt == null || liveAt.isAfter(now) ? now : liveAt;
            Point last = points.get(points.size() - 1);
            if (at.isAfter(last.at())) points.add(new Point(at, live.doubleValue()));
            else points.set(points.size() - 1, new Point(last.at(), live.doubleValue()));
        }
        if (points.size() < 2 || span <= 0) return null;
        List<Double> places = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        for (Point point : points) {
            places.add(Math.min(1, Math.max(0, Duration.between(from, point.at()).toSeconds() / span)));
            values.add(point.price());
        }
        Double reference = previousClose != null && previousClose.signum() > 0 ? Double.valueOf(previousClose.doubleValue()) : before;
        return new Course(places, values, reference);
    }

    /** The day the newest candle or price belongs to, as long as prices were made in its hours. */
    private static LocalDate lastSession(List<Candle> candles, Instant liveAt, TradingCalendar calendar, Instant now) {
        for (int i = candles.size() - 1; i >= 0; i--) {
            LocalDate day = calendar.dayOf(candles.get(i).time());
            if (!calendar.tradingDay(day)) continue;
            Instant opens = day.atTime(calendar.sessionOpen(day)).atZone(calendar.zone()).toInstant();
            if (!candles.get(i).time().isBefore(opens)) return day;
        }
        return null;
    }

    /** @param liveOn the day the live price was made; null when unknown */
    static Optional<Week> week(List<Candle> candles, BigDecimal live, LocalDate liveOn) {
        List<Candle> valid = candles.stream().filter(candle -> candle.time() != null && candle.close() != null && candle.close().signum() > 0)
                .sorted(Comparator.comparing(Candle::time)).toList();
        if (valid.isEmpty()) return Optional.empty();
        LocalDate newest = day(valid.get(valid.size() - 1));
        LocalDate monday = newest.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        Candle before = null;
        List<Candle> week = new ArrayList<>();
        for (Candle candle : valid) {
            if (day(candle).isBefore(monday)) before = candle;
            else week.add(candle);
        }
        if (before == null || week.isEmpty()) return Optional.empty();
        double base = before.close().doubleValue();
        List<Double> places = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        places.add(0.0);
        values.add(base);
        for (Candle candle : week) {
            places.add(Math.min(1, (day(candle).getDayOfWeek().getValue()) / 5.0));
            values.add(candle.close().doubleValue());
        }
        // The price of the same day is at least as fresh as its candle.
        if (live != null && live.signum() > 0 && newest.equals(liveOn)) values.set(values.size() - 1, live.doubleValue());
        double last = values.get(values.size() - 1);
        return Optional.of(new Week((last / base - 1) * 100, new Course(places, values, base), day(before), newest));
    }

    /** A daily candle carries the start of its day, for the American exchanges in German time of the same date. */
    private static LocalDate day(Candle candle) {
        return candle.time().atZone(TodayMoment.ZONE).toLocalDate();
    }

    static OptionalDouble change(Course course) {
        if (course == null || course.reference() == null || course.reference() <= 0) return OptionalDouble.empty();
        return OptionalDouble.of((course.values().get(course.values().size() - 1) / course.reference() - 1) * 100);
    }
}
