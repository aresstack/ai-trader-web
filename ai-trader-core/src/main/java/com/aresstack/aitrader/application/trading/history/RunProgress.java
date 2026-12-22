package com.aresstack.aitrader.application.trading.history;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.strategy.Observation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Where a run stands, so a continued shadow run picks up after its last decision instead of
 * deciding anything twice. Stored next to the run; everything up to {@code asOf} is frozen.
 *
 * @param asOf         close of the last bar the run has processed
 * @param freeCapital  capital not bound in a position; {@code null} for a run without capital
 * @param observations observations per strategy slot ("entry", "exit0", …) as of {@code asOf}
 * @param pending      virtual orders that wait for the next bar
 * @param recorded     observation ids that already led to a trade or a skipped signal
 * @param findings     what the run as a whole has to say, e.g. missing data or an invalid spec
 * @param benchmark    result of the benchmark over the processed period; {@code null} when none was asked
 */
public record RunProgress(Instant asOf, BigDecimal freeCapital, Map<String, List<Observation>> observations,
                          List<PendingOrder> pending, List<String> recorded, List<Finding> findings, BigDecimal benchmark) {
    /**
     * A virtual order that has not been filled yet.
     *
     * @param tradeId     simulated trade the order belongs to
     * @param limit       limit of a resting sale; {@code null} for an order at the next tradable price
     * @param observation signal that caused it; empty string for none
     */
    public record PendingOrder(String tradeId, OrderDraft.Side side, OrderIntent intent, BigDecimal quantity, BigDecimal limit,
                               Instant createdAt, String observation) {
    }

    public RunProgress {
        observations = observations == null ? Map.of() : Map.copyOf(observations);
        pending = pending == null ? List.of() : List.copyOf(pending);
        recorded = recorded == null ? List.of() : List.copyOf(recorded);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public static RunProgress empty() {
        return new RunProgress(null, null, Map.of(), List.of(), List.of(), List.of(), null);
    }
}
