package com.aresstack.aitrader.application.trading.derivative;

import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DividendOutlook;

import java.time.Instant;
import java.time.LocalDate;

/** Expected dividends of an underlying. Implementations read stored data only and never block on a network. */
@FunctionalInterface
public interface DividendSource {
    /**
     * @param currency currency the underlying is quoted in; payments in another currency are not usable
     * @param after    day the valuation refers to; payments with ex-day after it count
     * @param until    valuation date of the product, inclusive
     * @param knownAt  moment of the valuation; information that was collected later must not be used
     */
    DividendOutlook outlook(UnderlyingId underlying, String currency, LocalDate after, LocalDate until, Instant knownAt);

    static DividendSource none(String reason) {
        return (underlying, currency, after, until, knownAt) -> DividendOutlook.unknown(reason);
    }
}
