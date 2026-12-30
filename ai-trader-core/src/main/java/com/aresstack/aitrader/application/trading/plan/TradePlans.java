package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Versioned trade plans. A plan is opened from a headline, a watchlist entry, a detail view, a
 * chart or a finder; every later change appends a version with its reason and overwrites nothing.
 */
public interface TradePlans {
    /** Open a plan on an instrument with its first thesis; the underlying is resolved, never guessed. */
    TradePlan open(InstrumentRef underlyingInstrument, Thesis thesis, TradePlan.OpenedFrom from);

    /**
     * The same for a plan that says more from the start: product, prices, number of pieces.
     *
     * @param first what its first version holds besides the thesis; {@code null} for nothing
     */
    default TradePlan open(InstrumentRef underlyingInstrument, Thesis thesis, TradePlan.OpenedFrom from, PlanChange first) {
        TradePlan opened = open(underlyingInstrument, thesis, from);
        String reason = opened.current().reason();
        return first == null ? opened : revise(opened.id(), first, reason.isBlank() ? "Plan angelegt" : reason);
    }

    /** Append a version. A changed deadline, thesis or product always needs a reason. */
    TradePlan revise(PlanId id, PlanChange change, String reason);

    Optional<TradePlan> plan(PlanId id);

    /** All plans, most recently changed first. */
    List<TradePlan> plans();

    Subscription onChange(Consumer<TradePlan> listener);

    static TradePlans unavailable(String reason) {
        return new TradePlans() {
            @Override public TradePlan open(InstrumentRef underlyingInstrument, Thesis thesis, TradePlan.OpenedFrom from) { throw new UnsupportedOperationException(reason); }
            @Override public TradePlan revise(PlanId id, PlanChange change, String reason2) { throw new UnsupportedOperationException(reason); }
            @Override public Optional<TradePlan> plan(PlanId id) { return Optional.empty(); }
            @Override public List<TradePlan> plans() { return List.of(); }
            @Override public Subscription onChange(Consumer<TradePlan> listener) { return () -> { }; }
        };
    }
}
