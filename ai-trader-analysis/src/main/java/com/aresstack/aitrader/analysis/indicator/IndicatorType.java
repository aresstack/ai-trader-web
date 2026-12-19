package com.aresstack.aitrader.analysis.indicator;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The technical indicators the application offers. Each type knows its placement (over the
 * price or in its own pane), its parameters with defaults and ranges, and the reference lines
 * of its pane. Calculation lives behind {@link IndicatorEngine}; no UI type appears here.
 */
public enum IndicatorType {
    SMA("SMA", "Gleitender Durchschnitt", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 20)), new double[0], null),
    EMA("EMA", "Exponentieller Durchschnitt", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 20)), new double[0], null),
    BOLLINGER("Bollinger", "Bollinger-Bänder", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "Periode", 20),
                    new IndicatorParameter("deviations", "Abweichungen", 0.5, 5, 0.5, 2)), new double[0], null),
    SUPERTREND("Supertrend", "Supertrend", IndicatorPlacement.OVERLAY,
            List.of(IndicatorParameter.period("period", "ATR-Periode", 10),
                    new IndicatorParameter("multiplier", "Faktor", 1, 10, 0.5, 3)), new double[0], null),
    RSI("RSI", "Relative-Stärke-Index", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 14)), new double[] {30, 70}, new double[] {0, 100}),
    MACD("MACD", "MACD", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("fast", "Schnell", 12), IndicatorParameter.period("slow", "Langsam", 26),
                    IndicatorParameter.period("signal", "Signal", 9)), new double[] {0}, null),
    ATR("ATR", "Average True Range", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 14)), new double[0], null),
    ADX("ADX", "Trendstärke (ADX, +DI, -DI)", IndicatorPlacement.PANE,
            List.of(IndicatorParameter.period("period", "Periode", 14)), new double[] {25}, new double[] {0, 100}),
    OBV("OBV", "On-Balance-Volumen", IndicatorPlacement.PANE, List.of(), new double[0], null);

    private final String shortName;
    private final String label;
    private final IndicatorPlacement placement;
    private final List<IndicatorParameter> parameters;
    private final double[] guides;
    private final double[] fixedRange;

    IndicatorType(String shortName, String label, IndicatorPlacement placement, List<IndicatorParameter> parameters,
                  double[] guides, double[] fixedRange) {
        this.shortName = shortName;
        this.label = label;
        this.placement = placement;
        this.parameters = parameters;
        this.guides = guides;
        this.fixedRange = fixedRange;
    }

    public String shortName() {
        return shortName;
    }

    public String label() {
        return label;
    }

    public IndicatorPlacement placement() {
        return placement;
    }

    public List<IndicatorParameter> parameters() {
        return parameters;
    }

    public Optional<IndicatorParameter> parameter(String key) {
        return parameters.stream().filter(parameter -> parameter.key().equals(key)).findFirst();
    }

    /** Horizontal reference lines of the pane, e.g. 30 and 70 for the RSI. */
    public double[] guides() {
        return guides.clone();
    }

    /** Fixed value range of the pane, e.g. 0 to 100; null scales to the visible values. */
    public double[] fixedRange() {
        return fixedRange == null ? null : fixedRange.clone();
    }

    /** Stable lower-case identifier for commands, e.g. {@code "rsi"}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<IndicatorType> parse(String text) {
        if (text == null) return Optional.empty();
        for (IndicatorType type : values()) {
            if (type.name().equalsIgnoreCase(text) || type.shortName.equalsIgnoreCase(text)) return Optional.of(type);
        }
        return Optional.empty();
    }
}
