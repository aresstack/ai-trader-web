package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A chosen indicator with its parameters. Converts to and from the core's {@link OverlaySpec}
 * so chart configurations persist it without the core knowing the indicator catalogue.
 */
public record IndicatorSpec(IndicatorType type, Map<String, Double> parameters) {
    public IndicatorSpec {
        Objects.requireNonNull(type, "type");
        Map<String, Double> normalised = new LinkedHashMap<>();
        for (IndicatorParameter parameter : type.parameters()) {
            Double given = parameters == null ? null : parameters.get(parameter.key());
            normalised.put(parameter.key(), parameter.normalise(given == null ? parameter.defaultValue() : given));
        }
        parameters = Map.copyOf(normalised);
    }

    public static IndicatorSpec of(IndicatorType type) {
        return new IndicatorSpec(type, Map.of());
    }

    public IndicatorSpec with(String key, double value) {
        Map<String, Double> updated = new LinkedHashMap<>(parameters);
        updated.put(key, value);
        return new IndicatorSpec(type, updated);
    }

    public double value(String key) {
        Double value = parameters.get(key);
        if (value == null) throw new IllegalArgumentException("Unknown parameter " + key + " for " + type);
        return value;
    }

    public int intValue(String key) {
        return (int) Math.rint(value(key));
    }

    /** Short label such as {@code SMA 20} or {@code MACD 12/26/9}. */
    public String label() {
        if (type.parameters().stream().allMatch(IndicatorParameter::level)) return type.shortName();
        StringBuilder text = new StringBuilder(type.shortName()).append(' ');
        boolean first = true;
        for (IndicatorParameter parameter : type.parameters()) {
            // The lines of "too high" and "too low" are read off the chart, not off the name.
            if (parameter.level()) continue;
            if (!first) text.append('/');
            first = false;
            double value = parameters.get(parameter.key());
            text.append(parameter.integer() ? String.valueOf((int) value) : decimal(value));
        }
        return text.toString();
    }

    /** One decimal as before ({@code 2.0}), more only where needed ({@code 0.02}). */
    private static String decimal(double value) {
        String text = String.format(Locale.ROOT, "%.1f", value);
        if (Math.abs(Double.parseDouble(text) - value) < 1e-9) return text;
        return java.math.BigDecimal.valueOf(value).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    /**
     * The horizontal lines of the indicator's area: the user's upper and lower line where the indicator
     * has them (lower first), otherwise the fixed ones of its type.
     */
    public double[] guides() {
        if (!hasLevels()) return type.guides();
        double upper = value("upper");
        double lower = value("lower");
        return new double[] {Math.min(lower, upper), Math.max(lower, upper)};
    }

    /** Whether the user sets an upper and a lower line for this indicator. */
    public boolean hasLevels() {
        return parameters.containsKey("upper") && parameters.containsKey("lower");
    }

    /** Bars the indicator needs before its first reliable value. */
    public int warmUp() {
        return switch (type) {
            case SMA, EMA, BOLLINGER, SUPERTREND, RSI, ATR -> intValue("period");
            case MACD -> intValue("slow") + intValue("signal");
            case ADX -> 2 * intValue("period");
            case VOLUME, OBV, WEIGHTED_CLOSE, ACCUMULATION_DISTRIBUTION, AD_OSCILLATOR, PIVOT_POINTS -> 0;
            case FUND_REVENUE, FUND_NET_INCOME, FUND_EPS, FUND_DIVIDEND, FUND_DIVIDEND_YIELD, FUND_PE, FUND_PB, FUND_PS,
                 FUND_EQUITY_RATIO, FUND_CASH_FLOW -> 0;
            case TREND_DETECTION -> 3 * intValue("period");
            case TRADERS_DYNAMIC -> intValue("rsi") + intValue("band");
            case WMA, ENVELOPES, HIGHEST, LOWEST, CCI, WILLIAMS_R, STANDARD_DEVIATION, HISTORICAL_VOLATILITY ->
                    intValue("period");
            case PARABOLIC_SAR -> 2;
            case STOCHASTIC_FAST -> intValue("period") + intValue("signal") - 1;
            case STOCHASTIC_SLOW -> intValue("period") + intValue("smoothing") + intValue("signal") - 2;
            case AROON, MOMENTUM, ROC, DMI -> intValue("period") + 1;
        };
    }

    public OverlaySpec toOverlay() {
        Map<String, String> text = new LinkedHashMap<>();
        parameters.forEach((key, value) -> text.put(key, Double.toString(value)));
        return new OverlaySpec(type.name(), text);
    }

    /** Empty when the stored type is unknown to this version; unknown parameters are ignored. */
    public static Optional<IndicatorSpec> fromOverlay(OverlaySpec overlay) {
        return IndicatorType.parse(overlay.type()).map(type -> {
            Map<String, Double> values = new LinkedHashMap<>();
            overlay.parameters().forEach((key, value) -> {
                try {
                    values.put(key, Double.parseDouble(value));
                } catch (NumberFormatException ignored) {
                    // A malformed value falls back to the parameter's default.
                }
            });
            return new IndicatorSpec(type, values);
        });
    }
}
