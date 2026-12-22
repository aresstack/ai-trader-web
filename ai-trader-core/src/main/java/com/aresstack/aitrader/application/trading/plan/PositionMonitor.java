package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.plan.ExitDecision;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.PositionStatus;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Watches the positions that belong to plans: holdings, limits, break-even, exit signals. It
 * produces drafts and warnings only; no call here reaches a binding broker function.
 */
public interface PositionMonitor extends AutoCloseable {
    /** All watched positions of the selected account. */
    List<PositionStatus> positions();

    Optional<PositionStatus> position(PlanId plan);

    /** Resolve competing signals for a plan's position into at most one sell intention. */
    ExitDecision decide(PlanId plan, List<ExitSignal> signals);

    /** Raise a manual exit signal, e.g. a refuted thesis or an emergency exit. */
    ExitDecision raise(ExitSignal signal);

    Subscription onChange(Consumer<PositionStatus> listener);

    @Override void close();

    static PositionMonitor unavailable() {
        return new PositionMonitor() {
            @Override public List<PositionStatus> positions() { return List.of(); }
            @Override public Optional<PositionStatus> position(PlanId plan) { return Optional.empty(); }
            @Override public ExitDecision decide(PlanId plan, List<ExitSignal> signals) { throw new UnsupportedOperationException("Positionsüberwachung nicht verfügbar."); }
            @Override public ExitDecision raise(ExitSignal signal) { throw new UnsupportedOperationException("Positionsüberwachung nicht verfügbar."); }
            @Override public Subscription onChange(Consumer<PositionStatus> listener) { return () -> { }; }
            @Override public void close() { }
        };
    }
}
