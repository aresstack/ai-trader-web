package com.aresstack.aitrader.domain.alerts;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * How far an alarm is from going off.
 *
 * @param percent the way that is left, in percent; only for putting the nearest first, never negative
 * @param text    as the list shows it: "noch 1,2 %", "RSI 62", "in 3 Tagen"
 */
public record Distance(double percent, String text) {
    public Distance {
        percent = Double.isNaN(percent) ? Double.MAX_VALUE : Math.abs(percent);
        text = text == null ? "" : text;
    }

    /** The way from a price to a mark. */
    public static Optional<Distance> of(BigDecimal price, BigDecimal mark) {
        if (price == null || mark == null || price.signum() == 0) return Optional.empty();
        double way = Math.abs(mark.doubleValue() / price.doubleValue() - 1) * 100;
        return Optional.of(new Distance(way, "noch " + AlertText.percent(way)));
    }
}
