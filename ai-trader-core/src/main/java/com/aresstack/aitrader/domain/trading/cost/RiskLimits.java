package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.trading.Money;

/**
 * The user's own limits for new risk. They restrict buys only; a sale is never refused by them.
 *
 * @param maxStakePerUnderlying hard limit of capital at stake per underlying, across all products
 *                              on it, working buy orders and the checked draft included; {@code null} for none
 * @param maxStakePerPlan       guide value per plan; exceeding it warns; {@code null} for none
 * @param maxStressLossPerPlan  loss allowed in the worst configured scenario; {@code null} for none
 */
public record RiskLimits(Money maxStakePerUnderlying, Money maxStakePerPlan, Money maxStressLossPerPlan) {
    public static RiskLimits none() {
        return new RiskLimits(null, null, null);
    }
}
