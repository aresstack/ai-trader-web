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
        if (parameters.isEmpty()) return type.shortName();
        StringBuilder text = new StringBuilder(type.shortName()).append(' ');
        boolean first = true;
        for (IndicatorParameter parameter : type.parameters()) {
            if (!first) text.append('/');
            first = false;
            double value = parameters.get(parameter.key());
            text.append(parameter.integer() ? String.valueOf((int) value) : String.format(Locale.ROOT, "%.1f", value));
        }
        return text.toString();
    }

    /** Bars the indicator needs before its first reliable value. */
    public int warmUp() {
        return switch (type) {
            case SMA, EMA, BOLLINGER, SUPERTREND, RSI, ATR -> intValue("period");
            case MACD -> intValue("slow") + intValue("signal");
            case ADX -> 2 * intValue("period");
            case OBV -> 0;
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
