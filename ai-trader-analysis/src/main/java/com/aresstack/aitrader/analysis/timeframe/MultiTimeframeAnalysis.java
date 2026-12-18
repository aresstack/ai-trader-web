package com.aresstack.aitrader.analysis.timeframe;

import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.math.MathContext;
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
 * axis is normalised: every timeframe is stretched over the full width so that a day, a week
 * and five years can be compared at a glance. Prices stay on one common scale per mode.
 *
 * <p>Only candles the provider actually delivered are used; a timeframe without data is simply
 * not available. Pure Java, no UI dependency.
 */
public final class MultiTimeframeAnalysis {
    private final Map<Timeframe, List<Candle>> series = new EnumMap<>(Timeframe.class);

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

    /** Samples of a timeframe on the relative axis; a single candle sits at x = 1 (now). */
    public List<TimeframePoint> points(Timeframe timeframe, TimeframeMode mode) {
        List<Candle> candles = series.get(timeframe);
        if (candles == null) return List.of();
        double first = candles.get(0).close().doubleValue();
        double last = candles.get(candles.size() - 1).close().doubleValue();
        List<TimeframePoint> points = new ArrayList<>(candles.size());
        int count = candles.size();
        for (int i = 0; i < count; i++) {
            Candle candle = candles.get(i);
            double x = count == 1 ? 1 : (double) i / (count - 1);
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

    /** The sample of a timeframe closest to a relative position, for the crosshair. */
    public Optional<TimeframePoint> nearest(Timeframe timeframe, TimeframeMode mode, double x) {
        List<TimeframePoint> points = points(timeframe, mode);
        if (points.isEmpty()) return Optional.empty();
        int index = (int) Math.round(Math.max(0, Math.min(1, x)) * (points.size() - 1));
        return Optional.of(points.get(index));
    }

    /** Longest available timeframe, the natural reference area behind the others. */
    public Optional<Timeframe> longest(Collection<Timeframe> visible) {
        for (Timeframe timeframe : Timeframe.values()) {
            if (visible.contains(timeframe) && series.containsKey(timeframe)) return Optional.of(timeframe);
        }
        return Optional.empty();
    }
}
