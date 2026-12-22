package com.aresstack.aitrader.domain.trading.strategy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One chart pattern found in finished bars, e.g. a double top with its two highs and neckline.
 *
 * @param patternId   stable id, e.g. {@code swing-high}, {@code double-top}, {@code neckline-break}
 * @param points      the bars that form it, in time order
 * @param confirmedAt close of the bar that completed the pattern; never backdated
 * @param levels      named prices, e.g. {@code firstHigh}, {@code secondHigh}, {@code neckline}
 */
public record PatternMatch(String patternId, String label, List<Point> points, Instant confirmedAt,
                           Map<String, BigDecimal> levels, boolean bearish) {
    public record Point(String role, Instant time, BigDecimal price) {
    }

    public PatternMatch {
        points = points == null ? List.of() : List.copyOf(points);
        levels = levels == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(levels));
    }
}
