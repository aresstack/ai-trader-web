package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

public final class PortfolioValuation {
    private final String baseCurrency;
    private final BigDecimal knownValue;
    private final BigDecimal knownUnrealisedProfit;
    private final int missingValueCount;
    private final int missingProfitCount;

    public PortfolioValuation(String baseCurrency, BigDecimal knownValue, BigDecimal knownUnrealisedProfit,
                              int missingValueCount, int missingProfitCount) {
        this.baseCurrency = Objects.requireNonNull(baseCurrency, "baseCurrency");
        this.knownValue = Objects.requireNonNull(knownValue, "knownValue");
        this.knownUnrealisedProfit = Objects.requireNonNull(knownUnrealisedProfit, "knownUnrealisedProfit");
        this.missingValueCount = missingValueCount;
        this.missingProfitCount = missingProfitCount;
    }

    public String baseCurrency() { return baseCurrency; }
    public BigDecimal knownValue() { return knownValue; }
    public BigDecimal knownUnrealisedProfit() { return knownUnrealisedProfit; }
    public int missingValueCount() { return missingValueCount; }
    public int missingProfitCount() { return missingProfitCount; }
    public Optional<BigDecimal> totalValue() {
        return missingValueCount == 0 ? Optional.of(knownValue) : Optional.empty();
    }
    public Optional<BigDecimal> unrealisedProfit() {
        return missingProfitCount == 0 ? Optional.of(knownUnrealisedProfit) : Optional.empty();
    }
}
