package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.PortfolioPosition;
import com.aresstack.aitrader.domain.PortfolioValuation;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Value positions using current conversion rates; exclude cash and realised profit. */
public final class ValuePortfolio {
    public PortfolioValuation calculate(List<PortfolioPosition> positions, String baseCurrency) {
        Objects.requireNonNull(positions, "positions");
        if (baseCurrency == null || baseCurrency.trim().isEmpty()) {
            throw new IllegalArgumentException("Base currency is required.");
        }
        BigDecimal value = BigDecimal.ZERO;
        BigDecimal profit = BigDecimal.ZERO;
        int missingValues = 0;
        int missingProfits = 0;
        for (PortfolioPosition position : positions) {
            Objects.requireNonNull(position, "position");
            if (position.quantity().signum() == 0) continue;
            BigDecimal rate = rate(position, baseCurrency);
            if (position.marketPrice() == null || position.priceFactor() == null || rate == null) {
                missingValues++;
                missingProfits++;
                continue;
            }
            BigDecimal multiplier = position.quantity().multiply(position.priceFactor()).multiply(rate);
            value = value.add(position.marketPrice().multiply(multiplier));
            if (position.averageCost() == null) {
                missingProfits++;
            } else {
                profit = profit.add(position.marketPrice().subtract(position.averageCost()).multiply(multiplier));
            }
        }
        return new PortfolioValuation(baseCurrency, value, profit, missingValues, missingProfits);
    }

    private BigDecimal rate(PortfolioPosition position, String baseCurrency) {
        if (position.currency() == null || position.currency().trim().isEmpty()) return null;
        if (position.currency().equals(baseCurrency)) return BigDecimal.ONE;
        BigDecimal rate = position.conversionToBase();
        return rate != null && rate.signum() > 0 ? rate : null;
    }
}
