package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.domain.Candle;

import java.time.Instant;

/**
 * Maps business coordinates of one chart rendering pass to pixels and back.
 *
 * <p>The time axis of a trading chart is compressed: nights, weekends and holidays have no width.
 * Positions are therefore expressed as a fractional candle index (see {@link TradingTimeAxis}),
 * which the projection turns into pixels.
 */
public interface ChartProjection {
    /** Fractional candle index of a time; candle {@code i} is centred on index {@code i}. */
    double index(Instant time);

    /** Time at a fractional candle index; inverse of {@link #index(Instant)} for indices it produced. */
    Instant time(double index);

    /** Horizontal pixel of a fractional candle index. */
    double xOfIndex(double index);

    /** Fractional candle index at a horizontal pixel. */
    double indexOfX(double x);

    /** Vertical pixel of a price. */
    double y(double price);

    /** Price at a vertical pixel. */
    double price(double y);

    /** Plot bounds in pixels. */
    double left();

    double right();

    double top();

    double bottom();

    /** Number of candles in the chart, e.g. for a regression over closing prices. */
    int candleCount();

    Candle candle(int index);

    /** Decimals the prices of the chart's axis are written with. */
    default int decimals() {
        return 2;
    }

    /** A round price next to this one, as fine as the picture tells prices apart, see {@link PriceSteps}. */
    default double rounded(double price) {
        double perPixel = (price(top()) - price(bottom())) / Math.max(1, bottom() - top());
        return PriceSteps.round(price, perPixel, decimals()).doubleValue();
    }

    /** Price text in the precision of the chart's axis. */
    default String formatPrice(double price) {
        return String.format(java.util.Locale.GERMANY, "%,.2f", price);
    }

    default double x(Instant time) {
        return xOfIndex(index(time));
    }

    default double x(ChartPoint point) {
        return x(point.time());
    }

    default double y(ChartPoint point) {
        return y(point.price());
    }

    /** Business coordinates at a pixel. */
    default ChartPoint point(double x, double y) {
        return new ChartPoint(time(indexOfX(x)), price(y));
    }
}
