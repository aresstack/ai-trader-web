package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.DayReference;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.today.Kept;
import com.aresstack.aitrader.application.today.TodayLine.Course;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/**
 * How a price ran through its trading day, or through the week, from the broker's candles and its latest price. A day is
 * that of the paper's venue, by the same rule as in every chart (docs/domain/boersentage.md): the last one stays until the
 * next has prices and then begins anew with them.
 */
public final class DayCourses {
    private static final AggregationPeriod STEP = AggregationPeriod.FIFTEEN_MINUTES;
    /** Reaches back over a long weekend to the last trading day and the close before it. */
    private static final Duration BACK = Duration.ofDays(5);
    /** The first candle of a new day is asked for so often once the day has a price. */
    private static final Duration NEW_DAY = Duration.ofMinutes(1);
    /** Up to this part of the price a change is as good as none. */
    private static final double STILL = 0.0005;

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

    /** The hours of the venue. An index whose number names no country has those of the exchange it is listed at, if there is one. */
    private static VenueHours hours(Instrument instrument, Listing listing) {
        VenueHours hours = VenueHours.of(instrument, listing);
        return hours.known() || instrument == null || !instrument.isIndex() ? hours : VenueHours.of(null, listing);
    }

    /** The trading day of a quote where the paper is traded; empty while the broker does not say when it was made. */
    public static Optional<LocalDate> day(TodayInstruments.Found paper, MarketDataSnapshot quote) {
        return TodayQuotes.time(quote).map(at -> hours(paper.instrument(), paper.listing()).dateOf(at));
    }

    /**
     * The course of the day the latest price belongs to; empty without candles of it. In the first moments of a new day
     * that is so for a short time: the line of the day before would tell of another day than the change beside it.
     *
     * @param quote the latest price, with the close before its own day ({@link #settled})
     */
    public Optional<Course> course(TodayInstruments.Found paper, MarketDataSnapshot quote) {
        VenueHours hours = hours(paper.instrument(), paper.listing());
        Kept<List<Candle>> kept = candles(paper.listing());
        List<Candle> candles = kept.get().orElse(List.of());
        Instant at = TodayQuotes.time(quote).orElse(null);
        if (at != null && !candles.isEmpty() && hours.dateOf(candles.get(candles.size() - 1).time()).isBefore(hours.dateOf(at))) kept.notOlderThan(NEW_DAY);
        return Optional.ofNullable(day(candles, STEP.length(), hours, TodayQuotes.price(quote).orElse(null), at,
                quote == null ? null : quote.previousClose().orElse(null), now.get()));
    }

    /** The week that is over, or the running one on a trading day. */
    public Optional<Week> week(Listing listing, MarketDataSnapshot quote) {
        List<Candle> candles = daily(listing).get().orElse(List.of());
        return week(candles, TodayQuotes.price(quote).orElse(null), TodayQuotes.time(quote).map(at -> at.atZone(TodayMoment.ZONE).toLocalDate()).orElse(null));
    }

    // ── The close before ───────────────────────────────────────

    /**
     * The quote with the close before the day its price belongs to. While a day runs the broker states just that. Some time
     * after its end the "previous close" goes over to the close of the very day, against which it would have moved by
     * nothing; the daily candles tell both apart, as in the header of a chart. Until they are there, "nothing" is not said.
     */
    public MarketDataSnapshot settled(TodayInstruments.Found paper, MarketDataSnapshot quote) {
        BigDecimal price = TodayQuotes.price(quote).orElse(null);
        Instant at = TodayQuotes.time(quote).orElse(null);
        BigDecimal stated = quote == null ? null : quote.previousClose().filter(close -> close.signum() > 0).orElse(null);
        if (price == null || at == null || stated == null) return quote;
        VenueHours hours = hours(paper.instrument(), paper.listing());
        LocalDate day = hours.dateOf(at);
        if (!hours.over(day, now.get())) return quote;
        Kept<List<Candle>> kept = daily(paper.listing());
        // Read while the day was running, its last candle is not the close yet.
        kept.notOlderThan(Duration.between(hours.endOf(day), now.get()));
        List<Candle> daily = kept.get().orElse(List.of());
        BigDecimal close;
        if (daily.isEmpty()) close = Math.abs(price.doubleValue() / stated.doubleValue() - 1) > STILL ? stated : null;
        else close = DayReference.of(daily, day, price, stated, TodayMoment.ZONE).map(DayReference::price).orElse(stated);
        return stated.equals(close) ? quote : new MarketDataSnapshot(quote.listing(), quote.quality(), quote.last(), quote.bid(), quote.ask(),
                Optional.ofNullable(close), quote.open(), quote.high(), quote.low(), quote.dayVolume(), quote.receivedAt());
    }

    /**
     * The same for several papers whose moves stand side by side. Only prices of the newest day count: what has had none
     * since the day before has not moved, and stays as the broker states it.
     */
    public Map<ListingId, MarketDataSnapshot> settled(Collection<TodayInstruments.Found> papers, Map<ListingId, MarketDataSnapshot> prices) {
        Map<ListingId, LocalDate> days = new HashMap<>();
        for (TodayInstruments.Found paper : papers) {
            day(paper, prices.get(paper.listing().id())).ifPresent(day -> days.put(paper.listing().id(), day));
        }
        LocalDate newest = days.values().stream().max(Comparator.naturalOrder()).orElse(null);
        Map<ListingId, MarketDataSnapshot> result = new HashMap<>(prices);
        for (TodayInstruments.Found paper : papers) {
            ListingId id = paper.listing().id();
            if (days.containsKey(id) && days.get(id).equals(newest)) result.put(id, settled(paper, prices.get(id)));
        }
        return result;
    }

    /** Whether the close before one of these papers is still on its way. */
    public boolean settling(Collection<TodayInstruments.Found> papers) {
        return papers.stream().map(paper -> weeks.get(paper.listing().id())).anyMatch(kept -> kept != null && kept.pending());
    }

    // ── Reading ────────────────────────────────────────────────

    private Kept<List<Candle>> candles(Listing listing) {
        return days.computeIfAbsent(listing.id(), id -> new Kept<>(worker, nanos, Duration.ofMinutes(5), Duration.ofMinutes(1),
                () -> valid(market.history(listing, HistoryRequest.from(now.get().minus(BACK), TodayMoment.ZONE, STEP)).candles())));
    }

    private Kept<List<Candle>> daily(Listing listing) {
        return weeks.computeIfAbsent(listing.id(), id -> new Kept<>(worker, nanos, Duration.ofHours(3), Duration.ofMinutes(1),
                () -> valid(market.history(listing, new HistoryRequest(now.get().atZone(TodayMoment.ZONE).toLocalDate().minusDays(18),
                        AggregationPeriod.ONE_DAY)).candles())));
    }

    /** Only candles with a price, the oldest first. */
    private static List<Candle> valid(List<Candle> candles) {
        return candles.stream().filter(candle -> candle.time() != null && candle.close() != null && candle.close().signum() > 0)
                .sorted(Comparator.comparing(Candle::time)).toList();
    }

    // ── Drawing ────────────────────────────────────────────────

    /** One price at one moment. */
    private record Point(Instant at, double price) {
    }

    /**
     * The course of the day the live price belongs to, so that the line and the change beside it tell of the same day; null
     * while there is no candle of it. Without the time of the price it is the day of the newest candle.
     */
    static Course day(List<Candle> candles, Duration step, VenueHours hours, BigDecimal live, Instant liveAt, BigDecimal previousClose, Instant now) {
        List<Candle> known = valid(candles).stream().filter(candle -> !candle.time().isAfter(now)).toList();
        if (known.isEmpty()) return null;
        Instant at = liveAt == null || liveAt.isAfter(now) ? now : liveAt;
        LocalDate day = hours.dateOf(liveAt == null ? known.get(known.size() - 1).time() : at);
        List<Point> points = new ArrayList<>();
        Double before = null;
        for (Candle candle : known) {
            LocalDate date = hours.dateOf(candle.time());
            if (date.isAfter(day)) break;
            if (date.isBefore(day)) {
                // The close is that of the main session, not of the trading after it.
                if (before == null || !hours.known() || candle.time().isBefore(hours.endOf(date))) before = candle.close().doubleValue();
                continue;
            }
            if (points.isEmpty() && candle.open() != null && candle.open().signum() > 0) points.add(new Point(candle.time(), candle.open().doubleValue()));
            Instant end = candle.time().plus(step);
            // The close belongs to the end of its interval; the interval still running ends now.
            points.add(new Point(end.isAfter(now) ? now : end, candle.close().doubleValue()));
        }
        if (points.isEmpty()) return null;
        if (live != null && live.signum() > 0) {
            Point last = points.get(points.size() - 1);
            if (liveAt != null && at.isAfter(last.at())) points.add(new Point(at, live.doubleValue()));
            else points.set(points.size() - 1, new Point(last.at(), live.doubleValue()));
        }
        if (points.size() < 2) return null;
        Instant from = points.get(0).at();
        Instant to = points.get(points.size() - 1).at();
        // Where the end of the day is known, the part that is still to come stays empty.
        if (hours.known() && hours.endOf(day).isAfter(to)) to = hours.endOf(day);
        double span = Math.max(1, Duration.between(from, to).toMillis());
        List<Double> places = points.stream().map(point -> Duration.between(from, point.at()).toMillis() / span).toList();
        boolean stated = previousClose != null && previousClose.signum() > 0;
        return new Course(places, points.stream().map(Point::price).toList(), stated ? Double.valueOf(previousClose.doubleValue()) : before);
    }

    /** @param liveOn the day the live price was made; null when unknown */
    static Optional<Week> week(List<Candle> candles, BigDecimal live, LocalDate liveOn) {
        List<Candle> valid = valid(candles);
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
