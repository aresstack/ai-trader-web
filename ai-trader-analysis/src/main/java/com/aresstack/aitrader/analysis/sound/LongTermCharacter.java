package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.domain.Candle;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * What kind of long course an instrument has had, read from its daily candles (the multi-timeframe view's
 * longest row): the one classification the market music shares, so that an instrument sounds the same
 * everywhere. It describes the course and judges nothing: no word here says whether a company is good.
 *
 * <p>The limits are estimates, kept together at the top of this class, to be set on real examples. A class
 * is only given with at least {@link #MIN_YEARS} years of prices; everything that fits none clearly stays
 * {@link Kind#NEUTRAL}.
 *
 * @param kind          the class of the course
 * @param reason        the figure that led to the class, for a tooltip
 * @param trend         the trend running now, by the rule of the live music ({@link MarketTonality})
 * @param position      where the last price lies between the window's low (0) and high (1), on a log scale
 * @param years         how many years the prices span
 * @param factor        the last price as a multiple of the first
 * @param yearlyGrowth  the mean growth a year, 0.09 for nine percent
 * @param belowHigh     how far the last price lies below the window's high, 0 to 1
 * @param highYearsAgo  how long ago the window's high was
 * @param riseFactor    the steepest rise within {@link #RISE_YEARS} years, as a multiple
 * @param riseYears     how long that rise took
 * @param range         the window's high as a multiple of its low
 * @param valleyDepth   how far the window's low lay below the highest price before it, 0 to 1
 * @param recovered     how much of that fall has been made good since, 0 (still at the low) to 1 (back at that high)
 * @param lowYearsAgo   how long ago the window's low was
 * @param evenness      how close the log prices lie to a straight line, 0 to 1
 * @param direction     the net move against what a random walk of the same fluctuation would do: positive
 *                      is up, negative down, and beyond 1 either way the move is larger than chance alone
 *                      would usually make it; a description, no proof of a trend
 * @param directions    the same figure for each daily window of the multi-timeframe view the prices reach
 */
public record LongTermCharacter(Kind kind, Reason reason, Tonality trend, double position, double years,
                                double factor, double yearlyGrowth, double belowHigh, double highYearsAgo,
                                double riseFactor, double riseYears, double range, double valleyDepth,
                                double recovered, double lowYearsAgo, double evenness,
                                double direction, Map<Timeframe, Double> directions) {
    /** Below this many years of prices no class is given. */
    public static final double MIN_YEARS = 4;
    /** A steep rise: at least this multiple within {@link #RISE_YEARS} years, ending at the window's high, and still well above the start. */
    static final double STEEP_FACTOR = 2.5;
    static final double RISE_YEARS = 3;
    static final double STEEP_STILL_ABOVE_START = 1.5;
    /** Decay: at least this far below a high that is at least this old. */
    static final double DECAY_BELOW_HIGH = 0.35;
    static final double DECAY_HIGH_AGE = 1.5;
    /** Valley and recovery: the low at least this far below the high before it and this long ago, and at least this much of the fall made good. */
    static final double VALLEY_DEPTH = 0.35;
    static final double VALLEY_LOW_AGE = 0.5;
    static final double VALLEY_RECOVERED = 0.6;
    /** Further above the old high than this, the course is no longer a recovery but a rise. */
    static final double VALLEY_ABOVE_HIGH = 1.25;
    /** A steady rise: at least this growth a year, this even, and no further below the high than this. */
    static final double STEADY_GROWTH = 0.04;
    static final double STEADY_EVENNESS = 0.7;
    static final double STEADY_BELOW_HIGH = 0.15;
    /** A pendulum: less growth a year than this either way, a range of at most this multiple, and this many swings through the middle. */
    static final double PENDULUM_GROWTH = 0.04;
    static final double PENDULUM_RANGE = 2.2;
    static final int PENDULUM_SWINGS = 3;
    /** How far a class that held yesterday may miss its limits and still hold, so that it does not flip daily. */
    static final double HOLD = 0.15;

    /** The classes of a long course. */
    public enum Kind {
        STEADY_RISE("stetiger Anstieg"),
        PENDULUM("Pendeln"),
        STEEP_RISE("steiler Anstieg"),
        DECAY("Verfall"),
        RECOVERY("Tal und Erholung"),
        NEUTRAL("ohne Einordnung");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Which figure decided. */
    public enum Measure { YEARS_OF_HISTORY, RISE_FACTOR, BELOW_HIGH, RECOVERED, YEARLY_GROWTH, SWING_RANGE, UNCLEAR }

    /**
     * @param measure the figure that decided
     * @param value   its value: years, a multiple, or a share between 0 and 1
     * @param text    the same as half a German sentence for a tooltip
     */
    public record Reason(Measure measure, double value, String text) {
    }

    public LongTermCharacter {
        directions = Map.copyOf(directions);
    }

    /** {@link #direction()} for one daily window of the multi-timeframe view; empty where the prices do not reach that far back. */
    public OptionalDouble direction(Timeframe timeframe) {
        Double value = directions.get(timeframe);
        return value == null ? OptionalDouble.empty() : OptionalDouble.of(value);
    }

    /**
     * @param daily  daily candles, oldest first; candles without a positive close are passed over
     * @param closed how many of them are closed; the running candle counts as the last price, but the trend does not read it
     */
    public static LongTermCharacter of(List<Candle> daily, int closed) {
        return of(daily, closed, null);
    }

    /**
     * As {@link #of(List, int)}, but a class that held before keeps holding while the course misses its limits
     * by no more than {@link #HOLD}: an instrument's sound must not change from day to day at a border.
     */
    public static LongTermCharacter of(List<Candle> daily, int closed, Kind previous) {
        List<Candle> priced = new ArrayList<>();
        int closedPriced = 0;
        for (int i = 0; daily != null && i < daily.size(); i++) {
            Candle candle = daily.get(i);
            if (candle == null || candle.time() == null || candle.close() == null || candle.close().signum() <= 0) continue;
            priced.add(candle);
            if (i < closed) closedPriced++;
        }
        int n = priced.size();
        if (n < 2) {
            return new LongTermCharacter(Kind.NEUTRAL, tooShort(0), Tonality.NEUTRAL, 0.5, 0, 1, 0, 0, 0, 1, 0, 1, 0, 0, 0, 0, 0, Map.of());
        }
        double[] logs = new double[n];
        Instant[] times = new Instant[n];
        for (int i = 0; i < n; i++) {
            logs[i] = Math.log(priced.get(i).close().doubleValue());
            times[i] = priced.get(i).time();
        }
        double years = years(times[0], times[n - 1]);
        double net = logs[n - 1] - logs[0];
        int high = 0, low = 0;
        for (int i = 1; i < n; i++) {
            if (logs[i] > logs[high]) high = i;
            if (logs[i] < logs[low]) low = i;
        }
        double span = logs[high] - logs[low];
        double belowHigh = 1 - Math.exp(logs[n - 1] - logs[high]);
        double highYearsAgo = years(times[high], times[n - 1]);
        double yearlyGrowth = years > 0 ? Math.exp(net / years) - 1 : 0;
        double position = span > 0 ? (logs[n - 1] - logs[low]) / span : 0.5;

        // The steepest rise within RISE_YEARS: for every day the lowest price of the years before it.
        double rise = 0, riseYears = 0;
        int risePeak = 0, from = 0;
        for (int j = 0; j < n; j++) {
            while (years(times[from], times[j]) > RISE_YEARS) from++;
            int lowest = from;
            for (int i = from + 1; i <= j; i++) if (logs[i] < logs[lowest]) lowest = i;
            if (logs[j] - logs[lowest] > rise) {
                rise = logs[j] - logs[lowest];
                riseYears = years(times[lowest], times[j]);
                risePeak = j;
            }
        }
        boolean riseEndsAtHigh = logs[high] - logs[risePeak] < 0.1;

        // The valley: the highest price before the window's low, and how much of the fall from it is made good.
        int before = 0;
        for (int i = 1; i <= low; i++) if (logs[i] > logs[before]) before = i;
        double fall = logs[before] - logs[low];
        double valleyDepth = 1 - Math.exp(-fall);
        double recovered = fall > 1e-9 ? (logs[n - 1] - logs[low]) / fall : 0;
        double lowYearsAgo = years(times[low], times[n - 1]);

        int swings = swings(logs, logs[low], span);
        LongTermCharacter measured = new LongTermCharacter(Kind.NEUTRAL, null, MarketTonality.of(priced, closedPriced), position,
                years, Math.exp(net), yearlyGrowth, belowHigh, highYearsAgo, Math.exp(rise), riseYears, Math.exp(span),
                valleyDepth, recovered, lowYearsAgo, evenness(logs), direction(logs, 0), directions(logs, times));

        Kind kind;
        if (years < MIN_YEARS) kind = Kind.NEUTRAL;
        else if (previous != null && previous != Kind.NEUTRAL && measured.fits(previous, HOLD, riseEndsAtHigh, swings)) kind = previous;
        else {
            kind = Kind.NEUTRAL;
            for (Kind candidate : new Kind[]{Kind.STEEP_RISE, Kind.DECAY, Kind.RECOVERY, Kind.STEADY_RISE, Kind.PENDULUM}) {
                if (measured.fits(candidate, 0, riseEndsAtHigh, swings)) {
                    kind = candidate;
                    break;
                }
            }
        }
        return measured.as(kind);
    }

    /** Whether the measured course meets a class's limits, each loosened by the given share. */
    private boolean fits(Kind candidate, double slack, boolean riseEndsAtHigh, int swings) {
        double more = 1 - slack, less = 1 + slack;
        return switch (candidate) {
            case STEEP_RISE -> riseFactor >= 1 + (STEEP_FACTOR - 1) * more && riseEndsAtHigh && factor >= 1 + (STEEP_STILL_ABOVE_START - 1) * more;
            case DECAY -> belowHigh >= DECAY_BELOW_HIGH * more && highYearsAgo >= DECAY_HIGH_AGE * more;
            case RECOVERY -> valleyDepth >= VALLEY_DEPTH * more && lowYearsAgo >= VALLEY_LOW_AGE * more
                    && recovered >= VALLEY_RECOVERED * more
                    && recovered <= 1 + Math.log(VALLEY_ABOVE_HIGH) / -Math.log(1 - Math.min(0.99, valleyDepth)) * less;
            case STEADY_RISE -> yearlyGrowth >= STEADY_GROWTH * more && evenness >= STEADY_EVENNESS * more && belowHigh <= STEADY_BELOW_HIGH * less;
            case PENDULUM -> Math.abs(yearlyGrowth) < PENDULUM_GROWTH * less && range <= 1 + (PENDULUM_RANGE - 1) * less
                    && swings >= PENDULUM_SWINGS - (slack > 0 ? 1 : 0);
            case NEUTRAL -> true;
        };
    }

    private LongTermCharacter as(Kind kind) {
        Reason why = switch (kind) {
            case STEEP_RISE -> new Reason(Measure.RISE_FACTOR, riseFactor, String.format(Locale.GERMANY,
                    "in %.1f Jahren auf das %.1f-Fache gestiegen, jetzt %.0f %% unter dem Hoch", riseYears, riseFactor, belowHigh * 100));
            case DECAY -> new Reason(Measure.BELOW_HIGH, belowHigh, String.format(Locale.GERMANY,
                    "%.0f %% unter dem Hoch von vor %.1f Jahren", belowHigh * 100, highYearsAgo));
            case RECOVERY -> new Reason(Measure.RECOVERED, recovered, String.format(Locale.GERMANY,
                    "vor %.1f Jahren %.0f %% unter dem Hoch davor, davon %.0f %% wieder aufgeholt",
                    lowYearsAgo, valleyDepth * 100, Math.min(recovered, 9.99) * 100));
            case STEADY_RISE -> new Reason(Measure.YEARLY_GROWTH, yearlyGrowth, String.format(Locale.GERMANY,
                    "im Schnitt %+.0f %% im Jahr, gleichmäßig und nahe am Hoch", yearlyGrowth * 100));
            case PENDULUM -> new Reason(Measure.SWING_RANGE, range, String.format(Locale.GERMANY,
                    "pendelt seit %.0f Jahren ohne Richtung, das Hoch liegt %.0f %% über dem Tief", years, (range - 1) * 100));
            case NEUTRAL -> years < MIN_YEARS ? tooShort(years)
                    : new Reason(Measure.UNCLEAR, 0, "kein eindeutiger langfristiger Verlauf");
        };
        return new LongTermCharacter(kind, why, trend, position, years, factor, yearlyGrowth, belowHigh, highYearsAgo,
                riseFactor, riseYears, range, valleyDepth, recovered, lowYearsAgo, evenness, direction, directions);
    }

    private static Reason tooShort(double years) {
        return new Reason(Measure.YEARS_OF_HISTORY, years, String.format(Locale.GERMANY,
                "nur %.1f Jahre Kursgeschichte, für eine Einordnung braucht es %.0f", years, MIN_YEARS));
    }

    private static double years(Instant from, Instant to) {
        return Duration.between(from, to).toHours() / (24 * 365.25);
    }

    /** The net move from the given index to the end, divided by the fluctuation a candle times the root of their number. */
    public static double direction(double[] logs, int from) {
        int moves = logs.length - 1 - from;
        if (moves < 1) return 0;
        double net = logs[logs.length - 1] - logs[from];
        double mean = net / moves, squares = 0;
        for (int i = from + 1; i < logs.length; i++) {
            double deviation = logs[i] - logs[i - 1] - mean;
            squares += deviation * deviation;
        }
        double fluctuation = Math.sqrt(squares / moves);
        // A course without any fluctuation: a straight line is as clear a direction as there is, a flat one none.
        if (fluctuation < 1e-12) return Math.abs(net) < 1e-12 ? 0 : Math.signum(net) * 99;
        return net / (fluctuation * Math.sqrt(moves));
    }

    private static Map<Timeframe, Double> directions(double[] logs, Instant[] times) {
        Map<Timeframe, Double> result = new EnumMap<>(Timeframe.class);
        Instant end = times[times.length - 1];
        for (Timeframe timeframe : Timeframe.values()) {
            if (timeframe.intraday() || timeframe.span().isEmpty()) continue;
            Instant start = timeframe.nominalStart(end, ZoneOffset.UTC).orElseThrow();
            // The prices must reach back to the window's beginning, give or take a tenth of it.
            Instant tolerated = start.plus(Duration.between(start, end).dividedBy(10));
            if (times[0].isAfter(tolerated)) continue;
            int from = 0;
            while (from < times.length - 1 && times[from].isBefore(start)) from++;
            if (times.length - 1 - from < 5) continue;
            result.put(timeframe, direction(logs, from));
        }
        return result;
    }

    /** How close the log prices lie to a straight line through them (R squared). */
    private static double evenness(double[] logs) {
        int n = logs.length;
        double meanX = (n - 1) / 2.0, meanY = 0;
        for (double value : logs) meanY += value / n;
        double xy = 0, xx = 0, yy = 0;
        for (int i = 0; i < n; i++) {
            xy += (i - meanX) * (logs[i] - meanY);
            xx += (i - meanX) * (i - meanX);
            yy += (logs[i] - meanY) * (logs[i] - meanY);
        }
        return yy < 1e-12 ? 0 : xy * xy / (xx * yy);
    }

    /** How often the course went from clearly below the middle of its range to clearly above it or back. */
    private static int swings(double[] logs, double low, double span) {
        if (span <= 0) return 0;
        double upper = low + span * 0.65, lower = low + span * 0.35;
        int side = 0, swings = 0;
        for (double value : logs) {
            int now = value > upper ? 1 : value < lower ? -1 : 0;
            if (now == 0 || now == side) continue;
            if (side != 0) swings++;
            side = now;
        }
        return swings;
    }
}
