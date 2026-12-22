package com.aresstack.aitrader.domain.trading.plan;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One reason to sell pieces of a plan's position, as a rule or the user raised it.
 *
 * @param intent      what kind of exit; its priority decides between competing signals
 * @param quantity    pieces the signal wants sold; {@code null} for the whole free position
 * @param confirmedAt when the signal became valid: the close of the confirming bar, never earlier
 * @param forced      for time rules: true for a mandatory exit, false for a mere review
 */
public record ExitSignal(PlanId planId, ObservationId observation, String strategyId, OrderIntent intent,
                         BigDecimal quantity, Instant confirmedAt, boolean forced, List<String> explanation,
                         List<Finding> findings) {
    public ExitSignal {
        Objects.requireNonNull(planId, "planId");
        Objects.requireNonNull(intent, "intent");
        if (!intent.sells()) throw new IllegalArgumentException("An exit signal needs a selling intent.");
        Objects.requireNonNull(confirmedAt, "confirmedAt");
        strategyId = strategyId == null ? "" : strategyId;
        explanation = explanation == null ? List.of() : List.copyOf(explanation);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
