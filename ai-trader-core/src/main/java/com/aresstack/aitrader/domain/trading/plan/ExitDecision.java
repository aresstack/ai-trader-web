package com.aresstack.aitrader.domain.trading.plan;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;

import java.util.List;
import java.util.Optional;

/**
 * Competing exit signals resolved for one position: holdings and executed quantities are
 * reconciled first, then product termination, risk, thesis and profit target in that order. At
 * most one active sell intention exists for the same pieces.
 *
 * @param winner     the signal that is acted on; empty when none applies
 * @param draft      the one sell draft for it; empty when holdings are unreliable or nothing is free
 * @param superseded signals that lost, kept for the record
 * @param ambiguous  the order of events inside one bar is unknown; both outcomes are reported
 */
public record ExitDecision(Holdings holdings, Optional<ExitSignal> winner, Optional<PlannedOrder> draft,
                           List<ExitSignal> superseded, boolean ambiguous, List<Finding> findings) {
    public ExitDecision {
        winner = winner == null ? Optional.empty() : winner;
        draft = draft == null ? Optional.empty() : draft;
        superseded = superseded == null ? List.of() : List.copyOf(superseded);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
