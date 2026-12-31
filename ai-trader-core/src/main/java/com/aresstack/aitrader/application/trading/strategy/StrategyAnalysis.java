package com.aresstack.aitrader.application.trading.strategy;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.PatternMatch;
import com.aresstack.aitrader.domain.trading.strategy.ReviewRequest;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The strategy catalogue and its evaluation: list, explain, configure, check. The same calls
 * serve the desktop, the replay and a later assistant. Evaluation is deterministic, reads
 * finished bars only and never produces an order.
 */
public interface StrategyAnalysis {
    List<StrategyDefinition> catalog();

    Optional<StrategyDefinition> definition(String strategyId);

    /** The definition's defaults as a spec. */
    Optional<StrategySpec> defaults(String strategyId);

    /** What is wrong with a spec: unknown strategy or parameter, value out of range, unsupported interval. */
    List<Finding> validate(StrategySpec spec);

    /**
     * The spec with everything written into it that its rule would otherwise take from a setting of
     * the application, so that a stored result stays tied to what it was calculated with.
     */
    default StrategySpec fixed(StrategySpec spec) {
        return spec;
    }

    /**
     * What sells again what a buying strategy has bought, as in {@link #review}: its own counter signal with the same
     * settings where it has one, else the stop that follows the price. Empty when the strategies are not there.
     */
    default Optional<StrategySpec> exitFor(StrategySpec entry) {
        if (!CatalogStrategyIds.entries().contains(entry.strategyId())) return defaults(StrategyIds.E4_ATR_TRAIL);
        return defaults(CatalogStrategyIds.exitOf(entry.strategyId())).map(exit -> {
            StrategySpec same = exit;
            for (var setting : entry.parameters().entrySet()) {
                if (exit.parameters().containsKey(setting.getKey())) same = same.with(setting.getKey(), setting.getValue());
            }
            return same;
        });
    }

    /** Evaluate at {@code context.asOf()}; too little history or stale data yields findings, not a signal. */
    StrategyEvaluation evaluate(StrategySpec spec, StrategyContext context);

    /** Patterns in the finished bars as known at {@code asOf}. */
    List<PatternMatch> patterns(BarSeries bars, Instant asOf);

    /** Coverage of the catalogue of issue #37 plus the event rebound. */
    List<CoverageRow> coverage();

    /**
     * Every buying strategy on the daily bars of one security in one go: what each says today, and
     * what it would have made of the money compared with simply holding, after costs. Quick enough
     * to run whenever another security is looked at; call it on a worker nevertheless.
     */
    default StrategyReview review(ReviewRequest request) {
        return StrategyReview.none(List.of(), Finding.blocking(Finding.Codes.NOT_AVAILABLE, "Die Strategien lassen sich hier nicht prüfen."));
    }

    /**
     * One buying strategy closely: the way of the money day by day and what other stops, targets and holding times would
     * have brought. The same calculation as {@link #review}; call it on a worker as well.
     *
     * @param strategyId a buying strategy of the catalogue
     */
    default TryOut tryOut(ReviewRequest request, String strategyId) {
        return TryOut.none(review(request), request.rules());
    }

    static StrategyAnalysis unavailable(String reason) {
        return new StrategyAnalysis() {
            @Override public List<StrategyDefinition> catalog() { return List.of(); }
            @Override public Optional<StrategyDefinition> definition(String strategyId) { return Optional.empty(); }
            @Override public Optional<StrategySpec> defaults(String strategyId) { return Optional.empty(); }
            @Override public List<Finding> validate(StrategySpec spec) { return List.of(Finding.blocking(Finding.Codes.NOT_AVAILABLE, reason)); }
            @Override public StrategyEvaluation evaluate(StrategySpec spec, StrategyContext context) {
                return new StrategyEvaluation(spec, context.asOf(), null, null, List.of(Finding.blocking(Finding.Codes.NOT_AVAILABLE, reason)));
            }
            @Override public List<PatternMatch> patterns(BarSeries bars, Instant asOf) { return List.of(); }
            @Override public List<CoverageRow> coverage() { return List.of(); }
        };
    }
}
