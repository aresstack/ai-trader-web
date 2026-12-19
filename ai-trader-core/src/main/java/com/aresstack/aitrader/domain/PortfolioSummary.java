package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Totals over the valued positions of one account, in one currency only.
 *
 * <p>A total is present only when every open position contributed to it; otherwise the known
 * part and the number of missing positions are reported. Cash and realised profit are not part
 * of these totals.
 */
public record PortfolioSummary(String currency, int positionCount, BigDecimal knownCostBasis,
                               int missingCostBasis, BigDecimal knownUnrealisedProfit,
                               int missingProfit, int calculatedValues, int stalePrices,
                               int missingPrices) {
    public Optional<BigDecimal> costBasis() {
        return missingCostBasis == 0 && positionCount > 0 ? Optional.of(knownCostBasis) : Optional.empty();
    }

    public Optional<BigDecimal> unrealisedProfit() {
        return missingProfit == 0 && positionCount > 0 ? Optional.of(knownUnrealisedProfit) : Optional.empty();
    }

    /** Unrealised profit relative to the cost basis, when both totals are complete. */
    public Optional<BigDecimal> unrealisedProfitPercent() {
        Optional<BigDecimal> cost = costBasis();
        Optional<BigDecimal> profit = unrealisedProfit();
        if (cost.isEmpty() || profit.isEmpty() || cost.get().signum() == 0) return Optional.empty();
        return Optional.of(Percent.of(profit.get(), cost.get()));
    }
}
