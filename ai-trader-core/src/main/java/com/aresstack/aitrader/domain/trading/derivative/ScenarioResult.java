package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * What one scenario does to a position of a given size. All amounts are conditional on the path;
 * sales are valued at a modelled bid, the purchase at the observed ask.
 *
 * @param values           position value along the path
 * @param valueAtLow       position value at the lowest point of the path
 * @param interimLoss      largest loss against the purchase along the path, after costs; positive number
 * @param recoveryDay      first day the position is back at its purchase cost; empty when never
 * @param lossWithoutRecovery result when the underlying stays at the low until the last day
 * @param resultAtTarget   net result when the path's target is reached
 * @param terminated       whether the product ended early on the path, e.g. at a barrier
 */
public record ScenarioResult(Scenario scenario, BigDecimal quantity, List<Value> values, Optional<Money> valueAtLow,
                             Optional<Money> interimLoss, Optional<Integer> recoveryDay,
                             Optional<Money> lossWithoutRecovery, Optional<Money> resultAtTarget, boolean terminated,
                             List<Finding> findings) {
    /** Position value on one day of the path; empty when it cannot be calculated. */
    public record Value(int day, BigDecimal underlyingPrice, Optional<Money> positionValue) {
        public Value {
            positionValue = positionValue == null ? Optional.empty() : positionValue;
        }
    }

    public ScenarioResult {
        values = values == null ? List.of() : List.copyOf(values);
        valueAtLow = valueAtLow == null ? Optional.empty() : valueAtLow;
        interimLoss = interimLoss == null ? Optional.empty() : interimLoss;
        recoveryDay = recoveryDay == null ? Optional.empty() : recoveryDay;
        lossWithoutRecovery = lossWithoutRecovery == null ? Optional.empty() : lossWithoutRecovery;
        resultAtTarget = resultAtTarget == null ? Optional.empty() : resultAtTarget;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
