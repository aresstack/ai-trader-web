package com.aresstack.aitrader.domain.trading.plan;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.util.List;

/**
 * What a new plan version changes; every part that is {@code null} is carried over from the
 * current version.
 */
public record PlanChange(Thesis thesis, ThesisState state, String chartDeviation, InstrumentRef product,
                         DerivativeTerms productTerms, ValuationProfile profile, StrategySpec entry,
                         List<StrategySpec> exits, RiskLimits limits) {
    public static PlanChange state(ThesisState state) {
        return new PlanChange(null, state, null, null, null, null, null, null, null);
    }

    public static PlanChange thesis(Thesis thesis) {
        return new PlanChange(thesis, null, null, null, null, null, null, null, null);
    }

    public static PlanChange product(InstrumentRef product, DerivativeTerms terms, ValuationProfile profile) {
        return new PlanChange(null, null, null, product, terms, profile, null, null, null);
    }
}
