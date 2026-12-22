package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * One candidate measured against a valuation profile, with the reasons when it is rejected.
 *
 * @param maturityBucket      remaining-term group in days the product falls into
 * @param daysFromTarget      remaining days minus the profile's target days
 * @param strikeDistancePercent strike relative to the underlying, in percent
 * @param spread              ask minus bid per piece
 * @param minTargetQuantity   smallest tradable quantity that reaches the minimum net profit at the target
 * @param maxQuantity         largest quantity budget, stress loss and quoted sizes allow
 * @param chosenQuantity      quantity the figures below are calculated for
 * @param stake               purchase volume at the ask for that quantity
 * @param targetResult        net result at the target
 * @param interimLoss         largest loss along the base scenario
 * @param worstScenarioLoss   loss in the worst configured scenario
 * @param fees                purchase and sale fees used
 * @param comparable          false when the candidate differs from the reference in more than the
 *                            term, so no isolated maturity effect can be read from it
 * @param rejections          why the candidate does not qualify; empty when it does
 */
public record ProductAssessment(ProductCandidate candidate, Valuation valuation, int maturityBucket, long daysFromTarget,
                                Optional<BigDecimal> strikeDistancePercent, Optional<BigDecimal> spread,
                                Optional<BigDecimal> minTargetQuantity, Optional<BigDecimal> maxQuantity,
                                Optional<BigDecimal> chosenQuantity, Optional<Money> stake, Optional<Money> targetResult,
                                Optional<Money> interimLoss, Optional<Money> worstScenarioLoss, List<FeeQuote> fees,
                                List<ScenarioResult> scenarios, boolean comparable, List<Finding> rejections,
                                List<Finding> hints) {
    public ProductAssessment {
        strikeDistancePercent = or(strikeDistancePercent);
        spread = or(spread);
        minTargetQuantity = or(minTargetQuantity);
        maxQuantity = or(maxQuantity);
        chosenQuantity = or(chosenQuantity);
        stake = or(stake);
        targetResult = or(targetResult);
        interimLoss = or(interimLoss);
        worstScenarioLoss = or(worstScenarioLoss);
        fees = fees == null ? List.of() : List.copyOf(fees);
        scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
        rejections = rejections == null ? List.of() : List.copyOf(rejections);
        hints = hints == null ? List.of() : List.copyOf(hints);
    }

    private static <T> Optional<T> or(Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }

    public boolean qualifies() {
        return rejections.isEmpty();
    }
}
