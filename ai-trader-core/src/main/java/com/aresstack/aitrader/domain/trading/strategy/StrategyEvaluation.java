package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.trading.Finding;

import java.time.Instant;
import java.util.List;

/**
 * Result of evaluating one strategy at one moment.
 *
 * @param observations all observations after this evaluation, continued ones included
 * @param signals      signals confirmed by this evaluation; an unchanged confirmed observation yields none again
 * @param findings     why nothing could be decided, e.g. history too short, last bar unfinished, data stale
 */
public record StrategyEvaluation(StrategySpec spec, Instant asOf, List<Observation> observations,
                                 List<StrategySignal> signals, List<Finding> findings) {
    public StrategyEvaluation {
        observations = observations == null ? List.of() : List.copyOf(observations);
        signals = signals == null ? List.of() : List.copyOf(signals);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** Whether the data sufficed for a verdict at all; false is "incomplete", not "no signal". */
    public boolean complete() {
        return !Finding.anyBlocks(findings);
    }
}
