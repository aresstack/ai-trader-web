package com.aresstack.aitrader.analysis.timeframe;

import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Several timeframes of one instrument on a shared, relative time axis. Only the horizontal
 * axis is normalised: every timeframe's nominal span (eight years, one year, ten days, …) maps
 * onto the full width, ending at its latest candle. Prices stay on one common scale per mode.
 *
 * <p>The axis is anchored to the requested span, not to the delivered data. When the provider
 * returns five of eight years, the left three eighths stay empty and the five years occupy the
 * rest in their true proportion; nothing is stretched, interpolated or padded. Only candles the
 * provider actually delivered are used; a timeframe without data is simply not available.
 * Pure Java, no UI dependency.
 */
public final class MultiTimeframeAnalysis {
    /**
     * Weekends and holidays put the first delivered candle a few days behind the nominal start
     * (a Friday evening minus three weeks is a Friday evening, trading resumes on Monday; Easter
     * and Christmas stretch that to four and a half days). Only a longer gap is missing history.
     */
    static final Duration ALIGNMENT_TOLERANCE = Duration.ofDays(6);

    private final Map<Timeframe, List<Candle>> series = new EnumMap<>(Timeframe.class);
    private final ZoneId zone;

    public MultiTimeframeAnalysis() {
        this(ZoneId.systemDefault());
    }

    /** @param zone the calendar used to subtract spans like "eight years" from the latest candle */
    public MultiTimeframeAnalysis(ZoneId zone) {
        this.zone = zone;
    }

    public void put(Timeframe timeframe, List<Candle> candles) {
        if (candles == null || candles.isEmpty()) series.remove(timeframe);
        else series.put(timeframe, List.copyOf(candles));
    }

    public void remove(Timeframe timeframe) {
        series.remove(timeframe);
    }

    public void clear() {
        series.clear();
    }

    /** Timeframes with at least one candle, longest first. */
    public Set<Timeframe> available() {
        return series.isEmpty() ? EnumSet.noneOf(Timeframe.class) : EnumSet.copyOf(series.keySet());
    }

    public boolean isEmpty() {
        return series.isEmpty();
    }

    public List<Candle> candles(Timeframe timeframe) {
        return series.getOrDefault(timeframe, List.of());
    }

    /** Close of the most recent candle of the shortest available timeframe. */
    public Optional<BigDecimal> current() {
        for (int i = Timeframe.values().length - 1; i >= 0; i--) {
            List<Candle> candles = series.get(Timeframe.values()[i]);
            if (candles != null) return Optional.of(candles.get(candles.size() - 1).close());
        }
        return Optional.empty();
    }

    /**
     * How much of the timeframe's nominal span the delivered candles cover. The axis begins at
     * the nominal start when real history is missing, otherwise at the first candle.
     */
    public Optional<TimeframeCoverage> coverage(Timeframe timeframe) {
        List<Candle> candles = series.get(timeframe);
        if (candles == null) return Optional.empty();
        Instant first = candles.get(0).time();
        Instant last = candles.get(candles.size() - 1).time();
        Instant start = timeframe.nominalStart(last, zone)
                .filter(nominal -> Duration.between(nominal, first).compareTo(ALIGNMENT_TOLERANCE) > 0)
                .orElse(first);
        return Optional.of(new TimeframeCoverage(start, first, last));
    }

    /**
     * Samples of a timeframe on the relative axis. The candles are spread evenly over the part
     * of the width their history covers; a single candle sits at x = 1 (now).
     */
    public List<TimeframePoint> points(Timeframe timeframe, TimeframeMode mode) {
        List<Candle> candles = series.get(timeframe);
        if (candles == null) return List.of();
        double offset = coverage(timeframe).map(TimeframeCoverage::offset).orElse(0.0);
        double first = candles.get(0).close().doubleValue();
        double last = candles.get(candles.size() - 1).close().doubleValue();
        List<TimeframePoint> points = new ArrayList<>(candles.size());
        int count = candles.size();
        for (int i = 0; i < count; i++) {
            Candle candle = candles.get(i);
            double x = count == 1 ? 1 : offset + (double) i / (count - 1) * (1 - offset);
            points.add(new TimeframePoint(x, value(candle.close().doubleValue(), first, last, mode), candle.time(), candle.close()));
        }
        return points;
    }

    private static double value(double close, double first, double last, TimeframeMode mode) {
        return switch (mode) {
            case ABSOLUTE -> close;
            case RELATIVE_TO_CURRENT -> last == 0 ? 0 : (close / last - 1) * 100;
            case PERFORMANCE -> first == 0 ? 0 : (close / first - 1) * 100;
        };
    }

    /** Minimum and maximum plotted value over the given timeframes; empty without data. */
    public Optional<double[]> range(Collection<Timeframe> visible, TimeframeMode mode) {
        double minimum = Double.POSITIVE_INFINITY;
        double maximum = Double.NEGATIVE_INFINITY;
        for (Timeframe timeframe : visible) {
            for (TimeframePoint point : points(timeframe, mode)) {
                minimum = Math.min(minimum, point.value());
                maximum = Math.max(maximum, point.value());
            }
        }
        if (minimum == Double.POSITIVE_INFINITY) return Optional.empty();
        if (minimum == maximum) {
            double padding = Math.max(Math.abs(minimum) * 0.01, 0.5);
            return Optional.of(new double[] {minimum - padding, maximum + padding});
        }
        return Optional.of(new double[] {minimum, maximum});
    }

    /** Change from the first to the last close of a timeframe in percent. */
    public Optional<Double> change(Timeframe timeframe) {
        List<Candle> candles = series.get(timeframe);
        if (candles == null) return Optional.empty();
        BigDecimal first = candles.get(0).close();
        if (first.signum() == 0) return Optional.empty();
        BigDecimal last = candles.get(candles.size() - 1).close();
        return Optional.of(last.subtract(first).multiply(BigDecimal.valueOf(100)).divide(first, MathContext.DECIMAL64).doubleValue());
    }

    /**
     * The sample of a timeframe closest to a relative position, for the crosshair. Empty when
     * the position lies in the empty stretch before the timeframe's history, further than one
     * sample spacing from its first candle.
     */
    public Optional<TimeframePoint> nearest(Timeframe timeframe, TimeframeMode mode, double x) {
        List<TimeframePoint> points = points(timeframe, mode);
        if (points.isEmpty()) return Optional.empty();
        double target = Math.max(0, Math.min(1, x));
        int low = 0;
        int high = points.size() - 1;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (points.get(middle).x() < target) low = middle + 1;
            else high = middle;
        }
        if (low > 0 && target - points.get(low - 1).x() < points.get(low).x() - target) low--;
        double spacing = points.size() > 1 ? (points.get(points.size() - 1).x() - points.get(0).x()) / (points.size() - 1) : 1;
        if (points.get(low).x() - target > Math.max(spacing, 0.01)) return Optional.empty();
        return Optional.of(points.get(low));
    }

    /**
     * The sample of a timeframe that covers an actual instant: the last candle starting at or
     * before the instant. Empty when the instant lies before the timeframe's first candle or more
     * than one candle spacing after its last one, so a day's point has no marker in a range that
     * does not reach it.
     */
    public Optional<TimeframePoint> at(Timeframe timeframe, TimeframeMode mode, Instant time) {
        List<TimeframePoint> points = points(timeframe, mode);
        if (points.isEmpty() || time == null) return Optional.empty();
        if (time.isBefore(points.get(0).time())) return Optional.empty();
        int low = 0;
        int high = points.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (points.get(middle).time().isAfter(time)) high = middle - 1;
            else low = middle;
        }
        if (low == points.size() - 1 && points.size() > 1) {
            long spacing = (points.get(low).time().toEpochMilli() - points.get(0).time().toEpochMilli()) / (points.size() - 1);
            if (time.toEpochMilli() - points.get(low).time().toEpochMilli() > spacing) return Optional.empty();
        }
        return Optional.of(points.get(low));
    }

    /** Longest available timeframe, the natural reference area behind the others. */
    public Optional<Timeframe> longest(Collection<Timeframe> visible) {
        for (Timeframe timeframe : Timeframe.values()) {
            if (visible.contains(timeframe) && series.containsKey(timeframe)) return Optional.of(timeframe);
        }
        return Optional.empty();
    }
}
