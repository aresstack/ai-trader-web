package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoryRequest;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The stretch of time a chart of "today" asks for: the running trading day of its venue, outside
 * the trading hours the last one, so a chart opened at night or on a Sunday shows that day instead
 * of nothing. New candles follow it anyway, because every request reaches until now.
 *
 * <p>Where the answer is too thin to be read (the first minutes of a day, a share that hardly
 * trades, a holiday nobody knew of) the window is widened: first by the trading day before, then
 * once as far back as the provider serves the interval, and where even that is empty by two weeks,
 * which the provider answers in coarser candles. Of the last two only the latest days with prices
 * are kept.
 *
 * @param asked when the chart asked
 * @param day   first trading day asked for
 */
public record DayWindow(VenueHours hours, AggregationPeriod period, Instant asked, LocalDate day, Reach reach) {
    /** How far the window has been widened. */
    public enum Reach { DAY, DAY_BEFORE, WIDEST, BEYOND }

    /** Hardly traded paper has no price for days; coarse candles of its last trades are better than an empty chart. */
    private static final Duration BEYOND = Duration.ofDays(14);
    /** Days are kept until there are at least so many of the coarse candles. */
    private static final int COARSE_ENOUGH = 8;

    /** A day that begins further back than the provider serves is cut only while this much of its end remains. */
    private static final Duration WORTH_CUTTING = Duration.ofHours(2);

    public DayWindow {
        Objects.requireNonNull(hours, "hours");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(asked, "asked");
        Objects.requireNonNull(day, "day");
        reach = reach == null ? Reach.DAY : reach;
    }

    public static DayWindow of(VenueHours hours, Instant now, AggregationPeriod period) {
        return new DayWindow(hours, period, now, hours.dayAt(now), Reach.DAY);
    }

    /** A venue whose hours are not known counts as closed when its last price is older than this. */
    private static final Duration QUIET = Duration.ofMinutes(45);

    /** Whether these candles show a finished day: the venue is closed, as far as known by its hours, else by its silence. */
    public boolean finished(List<Candle> candles) {
        if (hours.known()) return !hours.running(asked);
        return !candles.isEmpty() && candles.getLast().time().plus(period.length()).isBefore(asked.minus(QUIET));
    }

    public HistoryRequest request() {
        Instant start = start();
        // The beginning of a day here is asked for as that day, as every other range is.
        LocalDate here = start.atZone(ZoneId.systemDefault()).toLocalDate();
        if (start.equals(here.atStartOfDay(ZoneId.systemDefault()).toInstant())) return new HistoryRequest(here, period);
        return HistoryRequest.from(start, hours.zone(), period);
    }

    Instant start() {
        if (period == AggregationPeriod.ONE_SECOND) {
            // The provider delivers only the oldest 4000 second candles of a range, so it begins close to its end.
            Instant end = hours.running(asked) ? asked : hours.endOf(day);
            return (end.isAfter(asked) ? asked : end).minus(ChartRange.SECONDS_WINDOW);
        }
        Instant earliest = asked.minus(served(period));
        if (reach == Reach.WIDEST) return earliest;
        if (reach == Reach.BEYOND) return asked.minus(BEYOND);
        Instant begin = hours.startOf(day);
        boolean cut = begin.isBefore(earliest) && earliest.isBefore(hours.endOf(day).minus(WORTH_CUTTING));
        return cut ? earliest : begin;
    }

    /** The wider window to ask for when these candles are too few to be read; empty when they are enough or nothing wider is served. */
    public Optional<DayWindow> widened(List<Candle> candles) {
        if (period == AggregationPeriod.ONE_SECOND || reach == Reach.BEYOND || slots(candles) >= enough(period)) return Optional.empty();
        return switch (reach) {
            case DAY -> Optional.of(new DayWindow(hours, period, asked, hours.before(day), Reach.DAY_BEFORE));
            case DAY_BEFORE -> Optional.of(new DayWindow(hours, period, asked, day, Reach.WIDEST));
            // The finest candles that exist are worth more than many coarse ones, however few they are.
            default -> candles.isEmpty() ? Optional.of(new DayWindow(hours, period, asked, day, Reach.BEYOND)) : Optional.empty();
        };
    }

    /**
     * Of the widest window only the latest day with prices, together with the days before it while
     * that alone is too thin. Any other window is shown as it came.
     */
    public List<Candle> cut(List<Candle> candles) {
        if ((reach != Reach.WIDEST && reach != Reach.BEYOND) || candles.size() < 2) return candles;
        int first = candles.size();
        while (first > 0) {
            LocalDate last = hours.dateOf(candles.get(first - 1).time());
            while (first > 0 && hours.dateOf(candles.get(first - 1).time()).equals(last)) first--;
            boolean enough = reach == Reach.BEYOND ? candles.size() - first >= COARSE_ENOUGH
                    : slots(candles.subList(first, candles.size())) >= enough(period);
            if (enough) break;
        }
        return candles.subList(first, candles.size());
    }

    /**
     * Whether an open chart has collected more than the running trading day and the one before it,
     * because it was left open for days: then it asks anew, before its range outgrows what the
     * provider serves for the interval.
     */
    public boolean outgrown(Instant now) {
        if (period == AggregationPeriod.ONE_SECOND) return false;
        LocalDate running = hours.dayAt(now);
        return running.isAfter(hours.dayAt(asked)) && hours.startOf(hours.before(running)).isAfter(start());
    }

    /** Intervals the candles span on their own days; intervals without a trade count, a night does not. */
    private int slots(List<Candle> candles) {
        long step = period.length().toMillis();
        long slots = 0;
        Candle previous = null;
        for (Candle candle : candles) {
            boolean sameDay = previous != null && hours.dateOf(previous.time()).equals(hours.dateOf(candle.time()));
            slots += sameDay ? Math.max(1, (candle.time().toEpochMilli() - previous.time().toEpochMilli()) / step) : 1;
            previous = candle;
        }
        return (int) Math.min(Integer.MAX_VALUE, slots);
    }

    /** Fewer candles than this say nothing about a course. */
    static int enough(AggregationPeriod period) {
        return switch (period) {
            case ONE_SECOND -> 0;
            case ONE_MINUTE -> 15;
            case FIVE_MINUTES -> 8;
            case FIFTEEN_MINUTES -> 6;
            case THIRTY_MINUTES -> 4;
            case ONE_HOUR, ONE_DAY -> 3;
        };
    }

    /** How far back the provider serves an interval; a longer range silently comes back in coarser candles. */
    static Duration served(AggregationPeriod period) {
        return switch (period) {
            case ONE_SECOND -> ChartRange.SECONDS_WINDOW;
            case ONE_MINUTE -> Duration.ofHours(4 * 24 + 23);
            case FIVE_MINUTES -> Duration.ofHours(3 * 24 + 23);
            case FIFTEEN_MINUTES, THIRTY_MINUTES -> Duration.ofDays(7);
            case ONE_HOUR -> Duration.ofDays(14);
            case ONE_DAY -> Duration.ofDays(30);
        };
    }
}
