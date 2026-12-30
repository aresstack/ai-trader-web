package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;

/**
 * A second security over the candles of a chart: what it was worth at the end of each of them, and how far
 * it moved since the place both are measured from.
 *
 * <p>Two securities rarely trade in the same minutes, so nothing is matched by position: every candle gets
 * the last price of the other that was known when the candle ended. Percentages of both begin at the same
 * moment, otherwise they would say nothing about each other.
 */
public final class Comparison {
    private Comparison() {
    }

    /**
     * The other security's last price known at the end of each candle, NaN where none was known yet. The
     * newest candle of the chart takes the newest price of the other, which may be of a running candle too.
     *
     * @param before the other's price before its first candle, e.g. its last daily close; NaN when not known
     * @param zone   decides which day a daily candle belongs to
     */
    public static double[] align(List<Candle> candles, AggregationPeriod period, List<Candle> other, AggregationPeriod otherPeriod,
                                 double before, ZoneId zone) {
        double[] aligned = new double[candles.size()];
        double known = before;
        int next = 0;
        for (int index = 0; index < aligned.length; index++) {
            Limit limit = Limit.of(candles.get(index).time(), period, otherPeriod, index == aligned.length - 1, zone);
            while (next < other.size() && limit.includes(other.get(next).time(), zone)) known = other.get(next++).close().doubleValue();
            aligned[index] = known;
        }
        return aligned;
    }

    /** How long without a new price makes the last one an old one. */
    private static final Duration SILENT = Duration.ofMinutes(30);
    private static final int SILENT_DAYS = 7;

    /**
     * Where {@link #align} only carries an old price along: the other's venue was closed, or it had no trades
     * for a while. A picture that shows these candles like the others would claim that the price stood still.
     */
    public static boolean[] resting(List<Candle> candles, AggregationPeriod period, List<Candle> other, AggregationPeriod otherPeriod, ZoneId zone) {
        boolean[] resting = new boolean[candles.size()];
        boolean daily = period == AggregationPeriod.ONE_DAY || otherPeriod == AggregationPeriod.ONE_DAY;
        // Daily closes behind candles of minutes: nothing is known about when the other was traded that day.
        if (daily && period != AggregationPeriod.ONE_DAY) return resting;
        Duration silent = otherPeriod.length().multipliedBy(3).compareTo(SILENT) > 0 ? otherPeriod.length().multipliedBy(3) : SILENT;
        int next = 0;
        for (int index = 0; index < resting.length; index++) {
            Instant candle = candles.get(index).time();
            Limit limit = Limit.of(candle, period, otherPeriod, index == resting.length - 1, zone);
            while (next < other.size() && limit.includes(other.get(next).time(), zone)) next++;
            if (next == 0) resting[index] = true;
            else if (daily) {
                resting[index] = other.get(next - 1).time().atZone(zone).toLocalDate().plusDays(SILENT_DAYS).isBefore(candle.atZone(zone).toLocalDate());
            } else {
                resting[index] = other.get(next - 1).time().plus(otherPeriod.length()).plus(silent).isBefore(candle.plus(period.length()));
            }
        }
        return resting;
    }

    /** Up to where the other's candles count for one candle of the chart: by day where one of both is daily, else by the instant. */
    private record Limit(LocalDate day, Instant start) {
        static Limit of(Instant candle, AggregationPeriod period, AggregationPeriod otherPeriod, boolean newest, ZoneId zone) {
            if (period == AggregationPeriod.ONE_DAY) return new Limit(candle.atZone(zone).toLocalDate(), null);
            // The close of a day is not known while that day is still running.
            if (otherPeriod == AggregationPeriod.ONE_DAY) return new Limit(candle.atZone(zone).toLocalDate().minusDays(1), null);
            Instant end = candle.plus(period.length());
            Duration needed = newest ? Duration.ofNanos(1) : otherPeriod.length();
            return new Limit(null, end.minus(needed));
        }

        /** Whether a candle that starts at this time counts. */
        boolean includes(Instant time, ZoneId zone) {
            return day != null ? !time.atZone(zone).toLocalDate().isAfter(day) : !time.isAfter(start);
        }
    }

    /** The last daily close before a day; NaN when the candles do not reach that far back. */
    public static double closeBefore(List<Candle> daily, LocalDate day, ZoneId zone) {
        for (int index = daily.size() - 1; index >= 0; index--) {
            if (daily.get(index).time().atZone(zone).toLocalDate().isBefore(day)) return daily.get(index).close().doubleValue();
        }
        return Double.NaN;
    }

    /**
     * What the charted security was worth where the percentages of a view begin: the price just before the
     * first visible candle, so that candle's own move counts. A view that begins with the first candle takes
     * the close of the day before, which makes a whole day read as it does everywhere else; without one the
     * first candle itself is the beginning.
     *
     * @param before the close before the first candle; NaN when not known or when the candles are daily ones
     */
    public static double ownBase(List<Candle> candles, int first, double before) {
        if (candles.isEmpty()) return Double.NaN;
        if (first > 0) return candles.get(Math.min(first, candles.size()) - 1).close().doubleValue();
        return Double.isNaN(before) ? candles.getFirst().close().doubleValue() : before;
    }

    /**
     * What the other security was worth at that same moment. One that has no price yet begins with its
     * first; NaN when it has none at all in this view.
     *
     * @param ownBefore   as for {@link #ownBase}
     * @param otherBefore the other's close before the first candle; NaN when not known
     */
    public static double otherBase(double[] aligned, int first, double ownBefore, double otherBefore) {
        if (first <= 0 && !Double.isNaN(ownBefore) && !Double.isNaN(otherBefore)) return otherBefore;
        return Arrays.stream(aligned).skip(Math.max(0, first - 1L)).filter(price -> !Double.isNaN(price) && price > 0).findFirst().orElse(Double.NaN);
    }

    /** The change in percent; NaN when one of both is not known. */
    public static double percent(double price, double base) {
        return base > 0 ? (price / base - 1) * 100 : Double.NaN;
    }
}
