package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Market data a valuation or a scenario starts from, each with its provenance.
 *
 * @param underlyingPrice price of the underlying in its own currency
 * @param volatility      annual volatility as a fraction, e.g. 0.25; unavailable when none is known
 * @param interestRate    annual rate as a fraction; unavailable falls back to zero and is reported
 * @param fxRate          units of the underlying currency per unit of the settlement currency,
 *                        e.g. USD per EUR; an amount in the underlying currency is divided by it
 * @param at              moment the valuation refers to
 */
public record MarketInputs(Sourced<BigDecimal> underlyingPrice, Sourced<BigDecimal> volatility,
                           Sourced<BigDecimal> interestRate, Sourced<BigDecimal> fxRate, Instant at) {
    public MarketInputs {
        Objects.requireNonNull(underlyingPrice, "underlyingPrice");
        volatility = volatility == null ? Sourced.unavailable("", "Keine Volatilität.") : volatility;
        interestRate = interestRate == null ? Sourced.unavailable("", "Kein Zins.") : interestRate;
        fxRate = fxRate == null ? Sourced.unavailable("", "Kein Wechselkurs.") : fxRate;
        Objects.requireNonNull(at, "at");
    }
}
