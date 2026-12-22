package com.aresstack.aitrader.application.trading.derivative;

import java.util.Objects;

/**
 * Where the derivative valuation finds interest rates and dividends. The composition root creates
 * one supply per trading desk and plugs the sources in as they become available; until then the
 * valuation works without them and says so.
 */
public final class CarrySupply {
    private volatile InterestRateSource rates = InterestRateSource.none("Keine Zinsquelle angebunden.");
    private volatile DividendSource dividends = DividendSource.none("Keine Dividendenquelle angebunden.");

    public InterestRateSource rates() {
        return rates;
    }

    public DividendSource dividends() {
        return dividends;
    }

    public CarrySupply rates(InterestRateSource source) {
        this.rates = Objects.requireNonNull(source, "source");
        return this;
    }

    public CarrySupply dividends(DividendSource source) {
        this.dividends = Objects.requireNonNull(source, "source");
        return this;
    }
}
