package com.aresstack.aitrader.analysis.drawing.analytics;

/**
 * A horizontal price level (retracement) or a vertical time position (time zone).
 *
 * @param ratio    the ratio that produced the level
 * @param position price for horizontal levels, time position for vertical ones
 */
public record Level(Ratio ratio, double position) {
}
