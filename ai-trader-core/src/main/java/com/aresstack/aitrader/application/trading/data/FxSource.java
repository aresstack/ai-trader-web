package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;

/** A source of exchange rates: units of {@code quoteCurrency} per unit of {@code baseCurrency}. */
@FunctionalInterface
public interface FxSource {
    Sourced<BigDecimal> rate(String baseCurrency, String quoteCurrency);
}
