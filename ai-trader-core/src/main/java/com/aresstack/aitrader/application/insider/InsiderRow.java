package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.application.research.history.DailyBar;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A deal as a list shows it: next to what the price has done since.
 *
 * @param since the price today against the close of that day, in percent with one decimal; null when it cannot be said
 * @param ahead an announced sale that is still to come
 */
public record InsiderRow(InsiderDeal deal, Double since, boolean ahead) {
    /**
     * @param bars  the daily prices of the share, the oldest first. They take part in a split, the price in a report does not.
     * @param price today's price in the currency of the daily prices; null when unknown
     */
    public static List<InsiderRow> of(InsiderDeals deals, List<DailyBar> bars, BigDecimal price) {
        return deals.all().stream().map(deal -> {
            boolean ahead = deals.ahead(deal);
            return new InsiderRow(deal, ahead ? null : since(deal.day(), bars, price), ahead);
        }).toList();
    }

    private static Double since(LocalDate day, List<DailyBar> bars, BigDecimal price) {
        if (price == null || bars.isEmpty() || bars.getFirst().session().isAfter(day)) return null;
        // A deal of today, or of a day without a price yet, has nothing behind it.
        if (!bars.getLast().session().isAfter(day)) return null;
        BigDecimal close = null;
        for (DailyBar bar : bars) {
            if (bar.session().isAfter(day)) break;
            close = bar.close();
        }
        if (close == null || close.signum() <= 0) return null;
        // One decimal is all anybody reads; the row stays the same while the price only trembles.
        return Math.round((price.doubleValue() / close.doubleValue() - 1) * 1000) / 10.0;
    }
}
