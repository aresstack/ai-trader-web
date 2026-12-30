package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.domain.Candle;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleFunction;

/**
 * Projection of a chart whose candles are evenly spaced and whose price axis is linear.
 * Candle {@code first} is centred half a step right of {@code left}.
 */
public final class LinearChartProjection implements ChartProjection {
    private final TradingTimeAxis axis;
    private final List<Candle> candles;
    private final double left;
    private final double right;
    private final double top;
    private final double bottom;
    private final int first;
    private final double step;
    private final double minimum;
    private final double maximum;
    private final DoubleFunction<String> format;
    private final int decimals;

    public LinearChartProjection(TradingTimeAxis axis, List<Candle> candles, double left, double right, double top,
                                 double bottom, int first, double step, double minimum, double maximum,
                                 DoubleFunction<String> format) {
        this(axis, candles, left, right, top, bottom, first, step, minimum, maximum, format, 2);
    }

    /** @param decimals decimals the prices of the axis are written with */
    public LinearChartProjection(TradingTimeAxis axis, List<Candle> candles, double left, double right, double top,
                                 double bottom, int first, double step, double minimum, double maximum,
                                 DoubleFunction<String> format, int decimals) {
        this.axis = Objects.requireNonNull(axis, "axis");
        this.candles = List.copyOf(candles);
        if (!(right > left) || !(bottom > top) || !(step > 0) || !(maximum > minimum)) {
            throw new IllegalArgumentException("Degenerate chart geometry.");
        }
        this.left = left;
        this.right = right;
        this.top = top;
        this.bottom = bottom;
        this.first = first;
        this.step = step;
        this.minimum = minimum;
        this.maximum = maximum;
        this.format = format;
        this.decimals = decimals;
    }

    @Override public double index(Instant time) { return axis.index(time); }

    @Override public Instant time(double index) { return axis.time(index); }

    @Override public double xOfIndex(double index) { return left + (index - first + 0.5) * step; }

    @Override public double indexOfX(double x) { return (x - left) / step - 0.5 + first; }

    @Override public double y(double price) { return top + (maximum - price) / (maximum - minimum) * (bottom - top); }

    @Override public double price(double y) { return maximum - (y - top) / (bottom - top) * (maximum - minimum); }

    @Override public double left() { return left; }

    @Override public double right() { return right; }

    @Override public double top() { return top; }

    @Override public double bottom() { return bottom; }

    @Override public int candleCount() { return candles.size(); }

    @Override public Candle candle(int index) { return candles.get(index); }

    @Override public int decimals() { return decimals; }

    @Override public String formatPrice(double price) {
        return format == null ? ChartProjection.super.formatPrice(price) : format.apply(price);
    }
}
