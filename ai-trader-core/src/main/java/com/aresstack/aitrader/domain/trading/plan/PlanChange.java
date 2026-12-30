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
                         List<StrategySpec> exits, RiskLimits limits, PlanLevels levels) {
    /** Leaves the levels as they are. */
    public PlanChange(Thesis thesis, ThesisState state, String chartDeviation, InstrumentRef product, DerivativeTerms productTerms,
                      ValuationProfile profile, StrategySpec entry, List<StrategySpec> exits, RiskLimits limits) {
        this(thesis, state, chartDeviation, product, productTerms, profile, entry, exits, limits, null);
    }

    public static PlanChange state(ThesisState state) {
        return new PlanChange(null, state, null, null, null, null, null, null, null);
    }

    public static PlanChange thesis(Thesis thesis) {
        return new PlanChange(thesis, null, null, null, null, null, null, null, null);
    }

    /** Other prices to buy and sell at, or another number of pieces. */
    public static PlanChange levels(PlanLevels levels) {
        return new PlanChange(null, null, null, null, null, null, null, null, null, levels);
    }

    public PlanChange with(PlanLevels other) {
        return new PlanChange(thesis, state, chartDeviation, product, productTerms, profile, entry, exits, limits, other);
    }

    public static PlanChange product(InstrumentRef product, DerivativeTerms terms, ValuationProfile profile) {
        return new PlanChange(null, null, null, product, terms, profile, null, null, null);
    }
}
