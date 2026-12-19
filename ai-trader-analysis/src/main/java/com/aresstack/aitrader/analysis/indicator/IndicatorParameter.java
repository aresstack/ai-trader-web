package com.aresstack.aitrader.analysis.indicator;

/** One adjustable parameter of an indicator with its allowed range and default. */
public record IndicatorParameter(String key, String label, double minimum, double maximum, double step,
                                 double defaultValue) {
    public static IndicatorParameter period(String key, String label, int defaultValue) {
        return new IndicatorParameter(key, label, 2, 500, 1, defaultValue);
    }

    public boolean integer() {
        return step == Math.rint(step) && minimum == Math.rint(minimum);
    }

    /** Clamp to the range and snap integer parameters to whole numbers. */
    public double normalise(double value) {
        double clamped = Math.max(minimum, Math.min(maximum, Double.isNaN(value) ? defaultValue : value));
        return integer() ? Math.rint(clamped) : clamped;
    }
}
