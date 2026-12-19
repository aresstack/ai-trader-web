package com.aresstack.aitrader.analysis.drawing.analytics;

/**
 * One level of a ratio based drawing.
 *
 * @param value factor applied to the reference distance, e.g. 0.618
 * @param label short caption shown next to the level, e.g. "61,8 %" or "1x2"
 */
public record Ratio(double value, String label) {
    public Ratio {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("ratio must be finite");
        if (label == null || label.isBlank()) throw new IllegalArgumentException("label required");
    }
}
