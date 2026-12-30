package com.aresstack.aitrader.application.trading.derivative;

import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Risk-free interest rates per currency and term, as published reference rates. */
@FunctionalInterface
public interface InterestRateSource {
    /**
     * The annual rate with continuous compounding, as a fraction, e.g. 0.021.
     *
     * @param currency   ISO code of the currency the product's underlying is quoted in
     * @param on         day the valuation refers to; a replay asks for the day it replays
     * @param tenorDays  calendar days to the valuation date
     * @return unavailable when no rate published on or before {@code on} is known
     */
    Sourced<BigDecimal> rate(String currency, LocalDate on, long tenorDays);

    /** Asks the publications again at once if the last attempt failed. A source that asks nobody has nothing to do. */
    default void readAgain() {
    }

    static InterestRateSource none(String reason) {
        return (currency, on, tenorDays) -> Sourced.unavailable("", reason);
    }
}
