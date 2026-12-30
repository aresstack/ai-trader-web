package com.aresstack.aitrader.analysis.reference;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.SplitRepair;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The daily closes of a security, ready to say at any price where it is heading. Worked out once, after that a question with
 * every new price costs next to nothing. Share splits the source has not worked in are, or a split would read as a crash.
 */
public final class TrendCourse {
    /** Too short for any statement. */
    public static final TrendCourse EMPTY = new TrendCourse(new int[0], new double[0]);

    /** The trading days, counted as {@link LocalDate#toEpochDay} does; eight years of dates would weigh much more. */
    private final int[] days;
    private final double[] closes;
    /** Per day the trend of its close and for how many days in a row it has been that one. */
    private final Map<TrendHorizon, byte[]> trends = new EnumMap<>(TrendHorizon.class);
    private final Map<TrendHorizon, int[]> runs = new EnumMap<>(TrendHorizon.class);

    private TrendCourse(int[] days, double[] closes) {
        this.days = days;
        this.closes = closes;
        for (TrendHorizon horizon : TrendHorizon.values()) {
            byte[] trend = horizon.trends(closes);
            int[] run = new int[trend.length];
            for (int i = 0; i < run.length; i++) run[i] = i > 0 && trend[i] == trend[i - 1] ? run[i - 1] + 1 : 1;
            trends.put(horizon, trend);
            runs.put(horizon, run);
        }
    }

    /**
     * @param daily candles of whole days, oldest first; the last one may still be running
     * @param zone  where the time of a candle is the beginning of its day
     */
    public static TrendCourse of(List<Candle> daily, ZoneId zone) {
        List<DailyBar> bars = new ArrayList<>(daily.size());
        for (Candle candle : daily) {
            if (candle.close() == null || candle.close().signum() <= 0) continue;
            LocalDate day = candle.time().atZone(zone).toLocalDate();
            // A source that repeats a day means its newer state.
            if (!bars.isEmpty() && !bars.getLast().session().isBefore(day)) {
                if (bars.getLast().session().isAfter(day)) continue;
                bars.removeLast();
            }
            bars.add(new DailyBar(day, candle.open(), candle.high(), candle.low(), candle.close(), candle.volume()));
        }
        if (bars.isEmpty()) return EMPTY;
        List<DailyBar> whole = SplitRepair.of(bars, bars.getLast().session().minusDays(1)).bars();
        return new TrendCourse(whole.stream().mapToInt(bar -> (int) bar.session().toEpochDay()).toArray(),
                whole.stream().mapToDouble(bar -> bar.close().doubleValue()).toArray());
    }

    /** Number of trading days. */
    public int size() {
        return closes.length;
    }

    /** The trends as of the last known close, the shortest first; empty without one. */
    public List<TrendReading> latest() {
        return size() == 0 ? List.of() : at(closes[size() - 1], day(size() - 1));
    }

    /**
     * The trends at a price, the shortest first.
     *
     * @param day the trading day the price belongs to: it takes the place of that day's close or comes as a new day behind the
     *            known ones. A price older than those says nothing new, then the last close counts.
     */
    public List<TrendReading> at(double price, LocalDate day) {
        int last = size() - 1;
        if (last < 0) return List.of();
        if (!(price > 0) || day == null || day.isBefore(day(last))) return latest();
        // How many finished days stand before the one the price belongs to.
        int before = day.equals(day(last)) ? last : last + 1;
        List<TrendReading> readings = new ArrayList<>(TrendHorizon.values().length);
        for (TrendHorizon horizon : TrendHorizon.values()) readings.add(at(horizon, price, day, before));
        return List.copyOf(readings);
    }

    private TrendReading at(TrendHorizon horizon, double price, LocalDate day, int before) {
        int known = before + 1;
        if (known < horizon.needed()) return new TrendReading(horizon, Situation.Trend.ANY, price, Double.NaN, false, 0, day, true, known);
        double average = (sum(before - horizon.average() + 1, before) + price) / horizon.average();
        int then = before - horizon.slope();
        double earlier = sum(then - horizon.average() + 1, then + 1) / horizon.average();
        Situation.Trend trend = TrendHorizon.trend(price, average, earlier);
        boolean goesOn = before > 0 && trends.get(horizon)[before - 1] == trend.ordinal();
        int sessions = goesOn ? runs.get(horizon)[before - 1] + 1 : 1;
        int first = before - sessions + 1;
        return new TrendReading(horizon, trend, price, average, average > earlier, sessions, first == before ? day : day(first),
                first == horizon.needed() - 1, known);
    }

    private LocalDate day(int index) {
        return LocalDate.ofEpochDay(days[index]);
    }

    /** The closes from one day to before another, added up. */
    private double sum(int from, int to) {
        double sum = 0;
        for (int i = from; i < to; i++) sum += closes[i];
        return sum;
    }
}
