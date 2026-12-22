package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.PlanId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * One setup a strategy is watching, from the first condition to its confirmation or its end. The
 * id is derived from strategy, listing, plan and the bar that started it, so the same unchanged
 * setup keeps its id over ticks, reconnects and restarts and never yields a second draft.
 *
 * @param startedAt   close of the bar that started the observation
 * @param confirmedAt close of the confirming bar; {@code null} until confirmed
 * @param endsAt      when the observation lapses, e.g. session end or thesis deadline; {@code null} for none
 * @param levels      levels fixed along the way, e.g. {@code referenceHigh}, {@code low}, {@code middleBand}, {@code resistance}, {@code neckline}
 */
public record Observation(ObservationId id, StrategySpec spec, String listingId, PlanId planId, State state,
                          Instant startedAt, Instant confirmedAt, Instant endsAt, Map<String, BigDecimal> levels,
                          List<String> explanation) {
    public enum State {
        WATCHING,
        CONFIRMED,
        /** The setup failed, e.g. a breakout above the tolerance or a refuted thesis. */
        DISCARDED,
        /** Session end or deadline passed without confirmation. */
        EXPIRED
    }

    public Observation {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(startedAt, "startedAt");
        levels = levels == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(levels));
        explanation = explanation == null ? List.of() : List.copyOf(explanation);
        if ((state == State.CONFIRMED) != (confirmedAt != null)) {
            throw new IllegalArgumentException("Exactly a confirmed observation carries a confirmation time.");
        }
    }

    /** The id every implementation derives for a setup; a reset or a new event passes a new {@code generation}. */
    public static ObservationId idFor(StrategySpec spec, String listingId, PlanId planId, Instant startedAt, int generation) {
        return new ObservationId(spec.strategyId() + ':' + spec.parameterVersion() + ':' + listingId + ':'
                + (planId == null ? "-" : planId.value()) + ':' + startedAt.getEpochSecond() + ':' + generation);
    }
}
