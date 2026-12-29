package com.aresstack.aitrader.analysis.indicator;

/** One adjustable parameter of an indicator with its allowed range and default. */
public record IndicatorParameter(String key, String label, double minimum, double maximum, double step,
                                 double defaultValue) {
    public static IndicatorParameter period(String key, String label, int defaultValue) {
        return new IndicatorParameter(key, label, 2, 500, 1, defaultValue);
    }

    /**
     * A line the user sets in the indicator's own area, such as 70 for the RSI: where the indicator says
     * "too high" or "too low". It is drawn there and is what a signal of the indicator goes by.
     */
    public static IndicatorParameter level(String key, String label, double minimum, double maximum, double step, double defaultValue) {
        return new IndicatorParameter(key, label, minimum, maximum, step, defaultValue);
    }

    /** True for the upper or lower line of an indicator; such a value does not appear in its short name. */
    public boolean level() {
        return key.equals("upper") || key.equals("lower");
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
