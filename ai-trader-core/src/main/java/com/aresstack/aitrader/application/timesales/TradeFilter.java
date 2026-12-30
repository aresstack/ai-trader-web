package com.aresstack.aitrader.application.timesales;

import java.math.BigDecimal;

/**
 * Which trades a list shows.
 *
 * @param minimum   smaller ones are left out; zero shows every trade
 * @param largeOnly only those that stand out among the trades of the list, see {@link TimeAndSalesView#large}
 */
public record TradeFilter(BigDecimal minimum, boolean largeOnly) {
    public static final TradeFilter ALL = new TradeFilter(BigDecimal.ZERO, false), LARGE = new TradeFilter(BigDecimal.ZERO, true);

    public TradeFilter {
        // The same number is the same filter, however it was written.
        minimum = minimum == null || minimum.signum() <= 0 ? BigDecimal.ZERO : minimum.stripTrailingZeros();
        if (minimum.scale() < 0) minimum = minimum.setScale(0);
    }

    public static TradeFilter from(BigDecimal pieces) {
        return new TradeFilter(pieces, false);
    }

    public boolean all() {
        return !largeOnly && minimum.signum() == 0;
    }

    public boolean shows(TimeAndSalesView view, TimeAndSalesView.Row row) {
        if (largeOnly && !view.large(row)) return false;
        return minimum.signum() == 0 || row.size() != null && row.size().compareTo(minimum) >= 0;
    }
}
