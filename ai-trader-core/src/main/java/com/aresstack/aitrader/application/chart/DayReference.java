package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * The close the change of a trading day is measured against, once that day is over.
 *
 * <p>While a day runs the broker's quote says what the close before was. At some time after the end it goes over to the
 * next day, and what it calls the previous close is then the close of the day that is still on screen; against that the
 * day would have moved by nothing. The daily candles tell both apart.
 *
 * @param day the day of that close; null when it is the previous close as the quote states it
 */
public record DayReference(BigDecimal price, LocalDate day) {

    /**
     * @param daily  daily candles, oldest first
     * @param day    the trading day whose change is wanted
     * @param last   the last price of that day
     * @param stated the previous close as the quote states it; null when it states none
     * @param zone   decides which day a daily candle belongs to
     * @return empty when neither the candles nor the quote know a close before
     */
    public static Optional<DayReference> of(List<Candle> daily, LocalDate day, BigDecimal last, BigDecimal stated, ZoneId zone) {
        Candle before = null;
        BigDecimal close = last;
        for (Candle candle : daily) {
            LocalDate date = candle.time().atZone(zone).toLocalDate();
            if (date.isBefore(day)) before = candle;
            else if (date.equals(day)) close = candle.close();
        }
        if (before == null) return Optional.ofNullable(stated).map(price -> new DayReference(price, null));
        // The quote's own figure stays as long as it means the same day, so every window shows the same change.
        if (stated != null && distance(stated, before.close()) <= distance(stated, close)) return Optional.of(new DayReference(stated, null));
        return Optional.of(new DayReference(before.close(), before.time().atZone(zone).toLocalDate()));
    }

    private static double distance(BigDecimal one, BigDecimal other) {
        return Math.abs(one.doubleValue() - other.doubleValue());
    }
}
