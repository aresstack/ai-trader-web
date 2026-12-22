package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.RunId;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Key figures of one run or of the real history. Real and simulated results are never added: a
 * report has exactly one origin. Losses are never removed after the fact.
 *
 * @param run             the run; empty for the real history
 * @param hitRate         wins divided by {@code decided}; empty without decided positions
 * @param decided         denominator of the hit rate: wins plus losses
 * @param profitFactor    sum of wins divided by sum of losses; empty without losses
 * @param capitalBound    largest capital bound at one time
 * @param costShare       costs relative to the gross result, in percent
 * @param independentPositions positions that did not overlap in underlying and time
 * @param withoutLargest  net result without the single most influential position
 * @param findings        e.g. small sample, indeterminate fills, missing coverage
 */
public record PerformanceReport(Origin origin, Optional<RunId> run, Money netProfit, Optional<Money> averageResult,
                                int wins, int losses, int neutral, int decided, Optional<BigDecimal> hitRate,
                                Optional<Money> averageWin, Optional<Money> averageLoss,
                                Optional<BigDecimal> profitFactor, Optional<Money> maxDrawdown,
                                Optional<Money> capitalBound, Optional<BigDecimal> costShare, int independentPositions,
                                int skippedSignals, Optional<Money> withoutLargest, Optional<Money> benchmark,
                                List<Finding> findings) {
    public enum Origin { REAL, SIMULATED }

    /** From this many positions on an interim report makes sense; it is a review, never a pass. */
    public static final int INTERIM_REPORT_FROM = 20;

    public PerformanceReport {
        run = run == null ? Optional.empty() : run;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
