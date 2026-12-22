package com.aresstack.aitrader.domain.trading.derivative;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * A conditional path of the underlying with optional shocks: "if the underlying does this, the
 * product is worth that". Never a forecast and never a hit probability.
 *
 * @param id               stable id, e.g. {@code base-21d}, {@code dip-3pct-14d-delay}
 * @param path             way points by calendar day from the start, day 0 first
 * @param volatilityShift  absolute change of the volatility, e.g. -0.05; {@code null} for none
 * @param fxShiftPercent   change of the exchange rate in percent; {@code null} for none
 */
public record Scenario(String id, String label, List<Point> path, BigDecimal volatilityShift, BigDecimal fxShiftPercent) {
    /**
     * @param day           calendar days after the start
     * @param changePercent underlying versus its start price, in percent, e.g. -3 or 8.5
     */
    public record Point(int day, BigDecimal changePercent) {
        public Point {
            if (day < 0) throw new IllegalArgumentException("Day must not be negative.");
            Objects.requireNonNull(changePercent, "changePercent");
        }
    }

    public Scenario {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("A scenario needs an id.");
        label = label == null ? id : label;
        path = List.copyOf(path);
        if (path.isEmpty()) throw new IllegalArgumentException("A scenario needs at least one point.");
        for (int i = 1; i < path.size(); i++) {
            if (path.get(i).day() <= path.get(i - 1).day()) throw new IllegalArgumentException("Path days must increase.");
        }
    }

    public int lastDay() {
        return path.get(path.size() - 1).day();
    }
}
