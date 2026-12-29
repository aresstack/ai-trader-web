package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.domain.Candle;

import java.util.List;
import java.util.Optional;

/**
 * The moment an indicator says something: the price crosses a moving average, the RSI rises above its upper
 * line, the MACD crosses its signal line. Which moment that is follows from the indicator and its own
 * parameters; nothing is set a second time for the sound.
 *
 * <p>One of these watches one indicator of one chart. It is handed every newly computed result and answers
 * with a direction at the moment the signal appears, and with nothing otherwise. A value that trembles
 * around its line does not signal again and again: it has to leave the line by a margin before the other
 * side counts. The first result after {@link #reset()} only tells where things stand and never signals.
 */
public final class IndicatorSignal {
    /** The signal says "up" (above the line, too high) or "down" (below the line, too low). */
    public enum Direction { UP, DOWN }

    /** What makes an indicator signal. */
    public enum Kind {
        /** The price crosses the indicator's line. */
        PRICE_CROSS("Kurs kreuzt die Linie"),
        /** The price leaves the band upwards or downwards. */
        BAND("Kurs verlässt das Band"),
        /** The indicator rises above its upper line or falls below its lower line. */
        LEVELS("Wert steigt über die obere oder fällt unter die untere Linie"),
        /** The indicator crosses its signal line. */
        SIGNAL_CROSS("Linie kreuzt ihre Signallinie"),
        /** The indicator crosses zero. */
        ZERO("Wert kreuzt die Nulllinie");

        private final String text;

        Kind(String text) {
            this.text = text;
        }

        /** In words for the user. */
        public String text() {
            return text;
        }
    }

    /** The share of the usual candle range the price must be past a line before it counts as crossed. */
    private static final double PRICE_MARGIN = 0.1;
    /** The same for two averages crossing each other, which move far more slowly than the price. */
    private static final double AVERAGE_MARGIN = 0.03;
    /** The share of the distance between upper and lower line a value must come back before it can signal again. */
    private static final double LEVEL_MARGIN = 0.05;
    /** The share of the indicator's own recent range a line must be past another one. */
    private static final double LINE_MARGIN = 0.03;
    private static final int RECENT = 60;

    private boolean known;
    private int side;

    /** What makes this kind of indicator signal; empty where it has no such moment. */
    public static Optional<Kind> kind(IndicatorType type) {
        return switch (type) {
            case SMA, EMA, WMA -> Optional.of(Kind.PRICE_CROSS);
            case BOLLINGER, ENVELOPES -> Optional.of(Kind.BAND);
            case RSI, STOCHASTIC_FAST, STOCHASTIC_SLOW, CCI, WILLIAMS_R -> Optional.of(Kind.LEVELS);
            case MACD -> Optional.of(Kind.SIGNAL_CROSS);
            case MOMENTUM, ROC -> Optional.of(Kind.ZERO);
            default -> Optional.empty();
        };
    }

    /** Whether this indicator can signal by crossing another moving average. */
    public static boolean average(IndicatorType type) {
        return type == IndicatorType.SMA || type == IndicatorType.EMA || type == IndicatorType.WMA;
    }

    /** Forgets where things stood: another security, another interval. The next result does not signal. */
    public void reset() {
        known = false;
        side = 0;
    }

    /**
     * The newest result of the indicator.
     *
     * @param candles the candles it was computed from, the running one included
     * @return the direction when the signal appears with this result
     */
    public Optional<Direction> next(IndicatorResult result, List<Candle> candles) {
        return next(result, candles, null);
    }

    /**
     * The newest result of a moving average that signals by crossing another one.
     *
     * @param other the other average, computed from the same candles; null for the indicator's own signal
     */
    public Optional<Direction> next(IndicatorResult result, List<Candle> candles, IndicatorResult other) {
        Optional<Kind> kind = kind(result.spec().type());
        if (kind.isEmpty() || candles.isEmpty()) return Optional.empty();
        int last = candles.size() - 1;
        int now;
        boolean zones = false;
        if (other != null) {
            now = cross(value(result, "value", last), value(other, "value", last),
                    AVERAGE_MARGIN * MarketTonality.usualRange(candles, last));
        } else {
            double price = candles.get(last).close() == null ? Double.NaN : candles.get(last).close().doubleValue();
            IndicatorSpec spec = result.spec();
            switch (kind.get()) {
                case PRICE_CROSS -> now = cross(price, value(result, "value", last), PRICE_MARGIN * MarketTonality.usualRange(candles, last));
                case BAND -> {
                    zones = true;
                    double upper = value(result, "upper", last);
                    double lower = value(result, "lower", last);
                    now = zone(price, lower, upper, LEVEL_MARGIN * (upper - lower));
                }
                case LEVELS -> {
                    zones = true;
                    double[] lines = spec.guides();
                    now = zone(value(result, primary(spec.type()), last), lines[0], lines[1], LEVEL_MARGIN * (lines[1] - lines[0]));
                }
                case SIGNAL_CROSS -> now = cross(value(result, "macd", last), value(result, "signal", last),
                        LINE_MARGIN * range(result.line("macd").orElse(null), last));
                case ZERO -> now = cross(value(result, "value", last), 0, LINE_MARGIN * range(result.line("value").orElse(null), last));
                default -> now = side;
            }
        }
        boolean first = !known;
        int before = side;
        known = true;
        side = now;
        // A crossing needs a side to come from; a zone is entered from anywhere.
        if (first || now == 0 || now == before || !zones && before == 0) return Optional.empty();
        return Optional.of(now > 0 ? Direction.UP : Direction.DOWN);
    }

    private static String primary(IndicatorType type) {
        return type == IndicatorType.STOCHASTIC_FAST || type == IndicatorType.STOCHASTIC_SLOW ? "k" : "value";
    }

    /** Above (+1) or below (-1) the other value by more than the margin; otherwise the side it was on. */
    private int cross(double value, double other, double margin) {
        if (Double.isNaN(value) || Double.isNaN(other)) return side;
        if (value > other + margin) return 1;
        if (value < other - margin) return -1;
        return side;
    }

    /** Above the upper line (+1), below the lower one (-1) or in between (0); a zone is left only by the margin. */
    private int zone(double value, double lower, double upper, double margin) {
        if (Double.isNaN(value) || Double.isNaN(lower) || Double.isNaN(upper)) return side;
        if (value > upper || side > 0 && value > upper - margin) return 1;
        if (value < lower || side < 0 && value < lower + margin) return -1;
        return 0;
    }

    private static double value(IndicatorResult result, String key, int index) {
        return result.line(key).map(line -> line.at(index)).orElse(Double.NaN);
    }

    /** How far the line moved over its last values. */
    private static double range(IndicatorLine line, int last) {
        if (line == null) return 0;
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (int i = last; i >= 0 && i > last - RECENT; i--) {
            double value = line.at(i);
            if (Double.isNaN(value)) continue;
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        return high > low ? high - low : 0;
    }
}
