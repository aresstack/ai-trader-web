package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * What a chart of a range asks the provider for, and which of the answered candles it shows.
 *
 * <p>A day is a trading day of the venue the paper itself is traded at ({@link VenueHours#dateOf}). "Today" is the last
 * trading day as a whole until the first price of the new one arrives; from then on only the new one, written from its
 * beginning. Five days on a Sunday are Monday to Friday. A month or a year begins that long before the last trading day,
 * so no range is ever empty because a new day, week or month has only just begun. The candles decide that, not the clock
 * and no table of opening hours: whatever is asked for reaches until now, and {@link #shown} is applied to every answer
 * and after every new price.
 *
 * <p>The calendar of the venue only says how far back to ask. Where an answer holds fewer days than wanted (nobody has
 * traded yet, a holiday nobody knew of, a paper without prices for weeks) the question is widened step by step, at last
 * to a year, which the provider answers in coarser candles.
 *
 * @param asked when the chart asked
 * @param start from when on candles are asked for
 */
public record ChartSpan(ChartRange range, AggregationPeriod period, VenueHours hours, Instant asked, Instant start, Reach reach) {
    /** How far the question has been widened. */
    public enum Reach { EXPECTED, MORE, WIDEST, FORTNIGHT, YEAR }

    /** A single day that begins further back than the provider serves is cut only while this much of its end remains. */
    private static final Duration WORTH_CUTTING = Duration.ofHours(2);
    /** One-minute candles are certain only for a day: a question for one day stays below that where it can. */
    private static final Duration CERTAIN = Duration.ofHours(23);
    /** A venue whose hours are not known counts as closed when its last price is older than this. */
    private static final Duration QUIET = Duration.ofMinutes(45);
    /** A new day has to run this long before an open chart asks for it alone, so the provider has its candles by then. */
    private static final Duration RUNNING_IN = Duration.ofMinutes(10);

    public ChartSpan {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(hours, "hours");
        Objects.requireNonNull(asked, "asked");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(reach, "reach");
    }

    public static ChartSpan of(ChartRange range, AggregationPeriod period, VenueHours hours, Instant now) {
        if (!range.periods().contains(period)) throw new IllegalArgumentException("Unsupported history period.");
        return new ChartSpan(range, period, hours, now, expected(range, period, hours, now), Reach.EXPECTED);
    }

    private static Instant expected(ChartRange range, AggregationPeriod period, VenueHours hours, Instant now) {
        LocalDate last = hours.dayAt(now);
        if (period == AggregationPeriod.ONE_SECOND) return seconds(hours.running(now) ? now : hours.endOf(last));
        if (range.tradingDays() == 0) return midnight(last.minus(range.span()));
        // Before the first prices of a day the one before comes along, so there is something to show at once.
        LocalDate first = back(hours, last, range.tradingDays() - (hours.settled(now) ? 1 : 0));
        if (period == AggregationPeriod.ONE_DAY) return midnight(first);
        Instant start = hours.startOf(first);
        if (range.tradingDays() > 1) return start;
        if (start.isBefore(now.minus(CERTAIN))) start = hours.firstPricesOf(first);
        Instant earliest = now.minus(HistoryReach.longest(period));
        return start.isBefore(earliest) && earliest.isBefore(hours.endOf(first).minus(WORTH_CUTTING)) ? earliest : start;
    }

    public HistoryRequest request() {
        // The beginning of a day here is asked for as that day.
        LocalDate here = start.atZone(ZoneId.systemDefault()).toLocalDate();
        if (start.equals(midnight(here))) return new HistoryRequest(here, period);
        return HistoryRequest.from(start, hours.zone(), period);
    }

    // ── What of an answer is shown ──────────────────────────────

    /**
     * The candles of this range: its latest trading days that have prices.
     *
     * @param delivered the length the candles really have; a long question is answered in coarser ones
     * @return the same list when all of it belongs to the range
     */
    public List<Candle> shown(List<Candle> candles, AggregationPeriod delivered) {
        int first = firstShown(candles, delivered);
        return first == 0 ? candles : List.copyOf(candles.subList(first, candles.size()));
    }

    /** As {@link #shown}, for a curve: a line needs two prices, so the day before stays until the new one has its second. */
    public List<Candle> curve(List<Candle> candles, AggregationPeriod delivered) {
        List<Candle> shown = shown(candles, delivered);
        return shown.size() > 1 || shown.size() == candles.size() ? shown : shown(candles.subList(0, candles.size() - shown.size()), delivered);
    }

    private int firstShown(List<Candle> candles, AggregationPeriod delivered) {
        int index = candles.size();
        if (range.tradingDays() > 0) {
            for (int day = 0; day < range.tradingDays() && index > 0; day++) index = beginning(candles, index, delivered);
            return index;
        }
        if (candles.isEmpty()) return 0;
        LocalDate first = dateOf(candles.getLast(), delivered).minus(range.span());
        int start = 0;
        while (dateOf(candles.get(start), delivered).isBefore(first)) start++;
        return start;
    }

    /** Where the trading day begins that ends before this index. */
    private int beginning(List<Candle> candles, int end, AggregationPeriod delivered) {
        LocalDate day = dateOf(candles.get(end - 1), delivered);
        Instant start = delivered == AggregationPeriod.ONE_DAY ? midnight(day) : hours.startOf(day);
        int index = end - 1;
        while (index > 0 && !candles.get(index - 1).time().isBefore(start)) index--;
        return index;
    }

    /** The trading day of a candle; daily candles carry it as the date here, wherever the venue lies. */
    private LocalDate dateOf(Candle candle, AggregationPeriod delivered) {
        return delivered == AggregationPeriod.ONE_DAY ? candle.time().atZone(ZoneId.systemDefault()).toLocalDate() : hours.dateOf(candle.time());
    }

    /**
     * Whether the last day on screen is finished: a new date has begun at the venue, its session has ended or, where
     * the hours are not known, nobody has traded for a while.
     */
    public boolean over(List<Candle> shown, AggregationPeriod delivered, Instant now) {
        if (shown.isEmpty()) return false;
        Candle last = shown.getLast();
        return hours.over(dateOf(last, delivered), now) || !hours.known() && last.time().plus(delivered.length()).isBefore(now.minus(QUIET));
    }

    // ── Asking for more ─────────────────────────────────────────

    /**
     * The wider question where this answer holds fewer trading days than the range shows; empty when it holds enough
     * or nothing wider is worth asking.
     *
     * @param lastPrice when the paper was last traded, if that is known; second candles are then asked for around it
     */
    public Optional<ChartSpan> widened(List<Candle> candles, AggregationPeriod delivered, Instant lastPrice) {
        if (period == AggregationPeriod.ONE_SECOND) return candles.isEmpty() ? earlierSeconds(lastPrice) : Optional.empty();
        int wanted = Math.max(1, range.tradingDays());
        int found = days(candles, delivered, wanted);
        if (found >= wanted) return Optional.empty();
        // A paper that is younger than the range, or hardly traded, is shown with the days it has.
        Reach last = found > 0 ? Reach.WIDEST : Reach.YEAR;
        for (int next = reach.ordinal() + 1; next <= last.ordinal(); next++) {
            Reach further = Reach.values()[next];
            Instant from = from(further, wanted - found);
            if (from.isBefore(start)) return Optional.of(new ChartSpan(range, period, hours, asked, from, further));
        }
        return Optional.empty();
    }

    private Instant from(Reach further, int missing) {
        boolean daily = period == AggregationPeriod.ONE_DAY;
        if (further == Reach.YEAR) return start.minus(Duration.ofDays(365));
        // A range of months without a single price: only a much longer look back finds one.
        if (range.tradingDays() == 0) return start;
        return switch (further) {
            case MORE -> daily ? midnight(back(hours, start.atZone(ZoneId.systemDefault()).toLocalDate(), missing))
                    : hours.startOf(back(hours, hours.dateOf(start), missing));
            case WIDEST -> daily ? start.minus(Duration.ofDays(30)) : asked.minus(HistoryReach.longest(period));
            default -> asked.minus(Duration.ofDays(14));
        };
    }

    /** Seconds without a trade: those before the last one, or before the end of the day before while its time is not known. */
    private Optional<ChartSpan> earlierSeconds(Instant lastPrice) {
        if (reach != Reach.EXPECTED && reach != Reach.MORE) return Optional.empty();
        boolean known = lastPrice != null && lastPrice.isBefore(asked);
        if (!known && reach == Reach.MORE) return Optional.empty();
        Instant from = seconds(known ? lastPrice.plusSeconds(1) : hours.endOf(hours.before(hours.dayAt(asked))));
        return from.isBefore(start) ? Optional.of(new ChartSpan(range, period, hours, asked, from, known ? Reach.WIDEST : Reach.MORE)) : Optional.empty();
    }

    /** How many trading days with prices there are; counting ends at the number that is enough. */
    private int days(List<Candle> candles, AggregationPeriod delivered, int enough) {
        int days = 0;
        for (int index = candles.size(); index > 0 && days < enough; days++) index = beginning(candles, index, delivered);
        return days;
    }

    /**
     * Whether an open chart should ask anew: a new trading day has begun since it asked, so the days before the range
     * are carried along for nothing, and left alone the question would outgrow what the provider serves for the interval.
     *
     * @param candles all candles the chart holds, also those it does not show
     */
    public boolean outgrown(List<Candle> candles, AggregationPeriod delivered, Instant now) {
        if (period == AggregationPeriod.ONE_SECOND || delivered == AggregationPeriod.ONE_DAY || candles.isEmpty()) return false;
        int first = beginning(candles, candles.size(), delivered);
        Instant begun = candles.get(first).time();
        return first > 0 && begun.isAfter(asked) && !now.isBefore(begun.plus(RUNNING_IN)) && hours.settled(now);
    }

    // ── Reading once ────────────────────────────────────────────

    /**
     * Reads the candles of a range once, as a chart shows them, and asks further back where an answer holds too few days.
     * It waits for the provider, so never call it on the thread of the interface.
     */
    public static HistoricalDataSnapshot load(ChartRange range, AggregationPeriod period, VenueHours hours, Instant now,
                                              Function<HistoryRequest, HistoricalDataSnapshot> history) {
        return load(range, period, hours, now, history, ChartSpan::shown);
    }

    /** As {@link #load}, for a curve. */
    public static HistoricalDataSnapshot loadCurve(ChartRange range, AggregationPeriod period, VenueHours hours, Instant now,
                                                   Function<HistoryRequest, HistoricalDataSnapshot> history) {
        return load(range, period, hours, now, history, ChartSpan::curve);
    }

    private interface Choice {
        List<Candle> of(ChartSpan span, List<Candle> candles, AggregationPeriod delivered);
    }

    private static HistoricalDataSnapshot load(ChartRange range, AggregationPeriod period, VenueHours hours, Instant now,
                                               Function<HistoryRequest, HistoricalDataSnapshot> history, Choice choice) {
        ChartSpan span = of(range, period, hours, now);
        HistoricalDataSnapshot answer = history.apply(span.request());
        for (Optional<ChartSpan> wider = span.widened(answer.candles(), answer.period(), null); wider.isPresent();
             wider = span.widened(answer.candles(), answer.period(), null)) {
            span = wider.get();
            HistoricalDataSnapshot more = history.apply(span.request());
            if (more.candles().isEmpty() && !answer.candles().isEmpty()) break;
            answer = more;
        }
        List<Candle> kept = choice.of(span, answer.candles(), answer.period());
        return kept == answer.candles() ? answer : new HistoricalDataSnapshot(answer.listing(), answer.period(), kept,
                answer.expectedClosingTime(), answer.lastAggregateEndTime());
    }

    private static LocalDate back(VenueHours hours, LocalDate day, int count) {
        LocalDate earlier = day;
        for (int i = 0; i < count; i++) earlier = hours.before(earlier);
        return earlier;
    }

    private static Instant midnight(LocalDate day) {
        return day.atStartOfDay(ZoneId.systemDefault()).toInstant();
    }

    /** The provider delivers only the oldest 4000 second candles of a range, so it begins close to its end. */
    private static Instant seconds(Instant end) {
        return end.minus(HistoryReach.SECONDS);
    }
}
