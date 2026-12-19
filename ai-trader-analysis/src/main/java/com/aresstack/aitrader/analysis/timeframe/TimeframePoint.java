package com.aresstack.aitrader.analysis.timeframe;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One plotted sample of a timeframe.
 *
 * @param x     position on the shared relative time axis, 0 = nominal start of the timeframe, 1 = now;
 *              with incomplete history the first sample sits to the right of 0
 * @param value plotted value in the chosen {@link TimeframeMode}
 * @param time  actual time of the candle, shown in the crosshair so crossings are not misread
 * @param price actual close price of the candle
 */
public record TimeframePoint(double x, double value, Instant time, BigDecimal price) {
}
