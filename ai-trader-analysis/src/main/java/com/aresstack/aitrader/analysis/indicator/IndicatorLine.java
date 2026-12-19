package com.aresstack.aitrader.analysis.indicator;

/**
 * One drawable series of an indicator, aligned index by index with the candles it was computed
 * from. {@code NaN} marks warm-up bars and gaps.
 *
 * @param key   stable name within the indicator, e.g. {@code upper}, {@code signal}, {@code histogram}
 * @param label human-readable name for legends and crosshair read-outs
 */
public record IndicatorLine(String key, String label, double[] values, Style style) {
    /** DOTS draws one marker per bar without connecting them, e.g. the Parabolic SAR. */
    public enum Style { LINE, DASHED, HISTOGRAM, BAND, DOTS }

    public double at(int index) {
        return index < 0 || index >= values.length ? Double.NaN : values[index];
    }

    public int length() {
        return values.length;
    }
}
