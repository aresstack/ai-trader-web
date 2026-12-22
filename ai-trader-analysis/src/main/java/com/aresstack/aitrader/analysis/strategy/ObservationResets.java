package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.domain.trading.strategy.Observation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The explicit reset of an observation. A plan gets one confirmed entry per strategy; only after
 * the user resets it does the rule start a new observation, from the moment of the reset and
 * under a new id. Pass the returned observation back in {@code StrategyContext.known}.
 */
public final class ObservationResets {
    /** Level that marks a reset and carries its time in epoch seconds. */
    public static final String RESET_AT = "resetAt";

    private ObservationResets() {
    }

    public static Observation reset(Observation observation, Instant at) {
        Map<String, BigDecimal> levels = new TreeMap<>(observation.levels());
        levels.put(RESET_AT, BigDecimal.valueOf(at.getEpochSecond()));
        List<String> explanation = new ArrayList<>(observation.explanation());
        explanation.add("Beobachtung zurückgesetzt; eine neue beginnt frühestens mit der nächsten Kerze.");
        return new Observation(observation.id(), observation.spec(), observation.listingId(), observation.planId(),
                Observation.State.DISCARDED, observation.startedAt(), null, observation.endsAt(), levels, explanation);
    }

    static boolean isReset(Observation observation) {
        return observation.levels().containsKey(RESET_AT);
    }
}
