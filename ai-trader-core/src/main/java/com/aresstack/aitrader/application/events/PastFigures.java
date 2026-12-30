package com.aresstack.aitrader.application.events;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Former quarterly results of a company next to what had been expected, as a data provider keeps them. The
 * calendar itself knows only the reports it has seen; this fills the quarters before.
 */
@FunctionalInterface
public interface PastFigures {
    /**
     * One quarter. Every figure is null when the provider does not state it.
     *
     * @param periodEnd last day of the quarter; null when the provider names the day of the report instead
     * @param reported  day of the report; null when the provider names the quarter only
     * @param currency  currency of the figures, e.g. "USD"
     */
    record Quarter(LocalDate periodEnd, LocalDate reported, BigDecimal epsEstimate, BigDecimal epsActual, BigDecimal revenueEstimate,
                   BigDecimal revenueActual, String currency) {
        public Quarter {
            currency = currency == null ? "" : currency.strip();
        }
    }

    /**
     * The last quarters, newest first, at most {@code most}. Empty when the provider does not know the
     * company or no key is set. May read from the network; never called on the user interface's thread.
     *
     * @param symbol ticker symbol in the US, e.g. "DMU"
     */
    List<Quarter> of(String symbol, int most);

    static PastFigures none() {
        return (symbol, most) -> List.of();
    }
}
