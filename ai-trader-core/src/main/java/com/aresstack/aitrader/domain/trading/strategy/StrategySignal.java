package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.plan.Direction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A confirmed result of a rule: a machine-derived signal, distinct from the manual thesis before
 * it and from any execution after it. A signal is no order and creates at most one draft.
 *
 * @param confirmedAt    close of the confirming bar; the earliest moment anything may act on it
 * @param referencePrice close of the confirming bar
 * @param target         target fixed at the signal, e.g. the middle band; {@code null} for none
 * @param explanation    the steps that led here, in order, with their bars and levels
 */
public record StrategySignal(ObservationId observation, String strategyId, int ruleVersion, Type type, Direction direction,
                             OrderIntent intent, Instant confirmedAt, BigDecimal referencePrice, BigDecimal target,
                             List<String> explanation, List<Finding> findings) {
    public enum Type { ENTRY, EXIT, WARNING }

    public StrategySignal {
        Objects.requireNonNull(observation, "observation");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(confirmedAt, "confirmedAt");
        explanation = explanation == null ? List.of() : List.copyOf(explanation);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
