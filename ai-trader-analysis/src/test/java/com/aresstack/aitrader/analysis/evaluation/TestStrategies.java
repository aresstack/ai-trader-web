package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.PatternMatch;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Small rules for replay tests. Each reads only the last finished candle of the series it is
 * handed, so a replay that leaked a later bar would change their answers.
 *
 * <ul>
 * <li>{@link #CROSS_UP}: entry when the close rises above {@code above} after a close at or below
 *     it; optional {@code target}. A close below {@code discardBelow} ends a watching observation.</li>
 * <li>{@link #STOP}: risk exit when the close falls below {@code below}.</li>
 * <li>{@link #TAKE}: profit exit when the close rises above {@code above}.</li>
 * </ul>
 */
final class TestStrategies implements StrategyAnalysis {
    static final String CROSS_UP = "test-cross-up";
    static final String STOP = "test-stop";
    static final String TAKE = "test-take";

    static StrategySpec spec(String id, Map<String, String> parameters) {
        return spec(id, parameters, StrategySpec.PriceKind.LAST);
    }

    static StrategySpec spec(String id, Map<String, String> parameters, StrategySpec.PriceKind kind) {
        Map<String, BigDecimal> values = new java.util.TreeMap<>();
        parameters.forEach((key, value) -> values.put(key, new BigDecimal(value)));
        return new StrategySpec(id, 1, values, AggregationPeriod.ONE_DAY, kind);
    }

    @Override public List<StrategyDefinition> catalog() { return List.of(); }
    @Override public Optional<StrategyDefinition> definition(String strategyId) { return Optional.empty(); }
    @Override public Optional<StrategySpec> defaults(String strategyId) { return Optional.empty(); }

    @Override public List<Finding> validate(StrategySpec spec) {
        return List.of(CROSS_UP, STOP, TAKE).contains(spec.strategyId()) ? List.of()
                : List.of(Finding.blocking("STRATEGY_UNKNOWN", "Unbekannte Strategie " + spec.strategyId() + "."));
    }

    @Override public StrategyEvaluation evaluate(StrategySpec spec, StrategyContext context) {
        List<Candle> candles = context.signalBars().closedCandles();
        if (candles.size() < 2) {
            return new StrategyEvaluation(spec, context.asOf(), context.known(), List.of(),
                    List.of(Finding.blocking(Finding.Codes.HISTORY_TOO_SHORT, "Zu wenig Historie.")));
        }
        Candle last = candles.get(candles.size() - 1);
        Candle before = candles.get(candles.size() - 2);
        List<Observation> observations = new ArrayList<>(context.known());
        List<StrategySignal> signals = new ArrayList<>();
        String listing = context.signalBars().listing().id().value();
        ObservationId id = Observation.idFor(spec, listing, context.plan().map(TradePlan::id).orElse(null), last.time(), 0);
        boolean known = observations.stream().anyMatch(observation -> observation.id().equals(id));
        BigDecimal above = spec.parameters().get("above");
        BigDecimal below = spec.parameters().get("below");
        switch (spec.strategyId()) {
            case CROSS_UP -> {
                BigDecimal discard = spec.parameters().get("discardBelow");
                if (!known && last.close().compareTo(above) > 0 && before.close().compareTo(above) <= 0) {
                    observations.add(observation(id, spec, listing, context, Observation.State.CONFIRMED, last.time()));
                    signals.add(new StrategySignal(id, spec.strategyId(), 1, StrategySignal.Type.ENTRY, Direction.LONG, OrderIntent.ENTRY,
                            context.asOf(), last.close(), spec.parameters().get("target"), List.of("Schluss über " + above), List.of()));
                } else if (!known && discard != null && last.close().compareTo(discard) < 0 && before.close().compareTo(discard) >= 0) {
                    observations.add(observation(id, spec, listing, context, Observation.State.DISCARDED, last.time()));
                }
            }
            case STOP -> {
                if (!known && context.position().isPresent() && last.close().compareTo(below) < 0) {
                    observations.add(observation(id, spec, listing, context, Observation.State.CONFIRMED, last.time()));
                    signals.add(new StrategySignal(id, spec.strategyId(), 1, StrategySignal.Type.EXIT, Direction.LONG, OrderIntent.RISK_EXIT,
                            context.asOf(), last.close(), null, List.of("Schluss unter " + below), List.of()));
                }
            }
            case TAKE -> {
                if (!known && context.position().isPresent() && last.close().compareTo(above) > 0) {
                    observations.add(observation(id, spec, listing, context, Observation.State.CONFIRMED, last.time()));
                    signals.add(new StrategySignal(id, spec.strategyId(), 1, StrategySignal.Type.EXIT, Direction.LONG, OrderIntent.PROFIT_TARGET,
                            context.asOf(), last.close(), null, List.of("Schluss über " + above), List.of()));
                }
            }
            default -> throw new IllegalArgumentException(spec.strategyId());
        }
        return new StrategyEvaluation(spec, context.asOf(), observations, signals, List.of());
    }

    private static Observation observation(ObservationId id, StrategySpec spec, String listing, StrategyContext context,
                                           Observation.State state, Instant started) {
        return new Observation(id, spec, listing, context.plan().map(TradePlan::id).orElse(null), state, started,
                state == Observation.State.CONFIRMED ? context.asOf() : null, null, Map.of(), List.of());
    }

    @Override public List<PatternMatch> patterns(BarSeries bars, Instant asOf) { return List.of(); }
    @Override public List<CoverageRow> coverage() { return List.of(); }
}
