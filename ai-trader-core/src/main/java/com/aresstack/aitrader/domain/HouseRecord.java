package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * A research house as the provider keeps count of it.
 *
 * @param name        the usual name, as in {@link AnalystRating#house()}
 * @param forecasts   how many of its forecasts the provider counts, null when not shown
 * @param hitRate     percent of them that came true so far, null when not shown
 * @param others      its latest calls on other shares, newest first
 * @param collectedAt when this was read, null when nothing was
 */
public record HouseRecord(String name, Integer forecasts, BigDecimal hitRate, List<OtherCall> others, Instant collectedAt) {
    public static final HouseRecord UNKNOWN = new HouseRecord("", null, null, List.of(), null);

    public HouseRecord {
        name = name == null ? "" : name;
        others = others == null ? List.of() : List.copyOf(others);
    }

    /** True when it says how often the house was right, or at least how much it was counted on. */
    public boolean counted() {
        return hitRate != null || forecasts != null;
    }
}
