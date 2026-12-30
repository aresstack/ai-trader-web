package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * All signals of one strategy over a whole history, for replays and backtests. The result is
 * what stepping through the history bar by bar would have received; no signal uses a bar after
 * its own confirmation.
 */
public final class StrategyScan {
    private StrategyScan() {
    }

    /**
     * Every moment a chart strategy says to sell again, over a whole history and whether anything
     * was held or not: the counter signals of its rule, oldest first, as {@code EXIT} signals. The
     * strategies of the catalogue that have no counter signal (their ids do not start with "k")
     * give none. A sell signal gets out of a purchase; it is no bet on falling prices.
     */
    public static StrategyEvaluation sells(StrategyAnalysis analysis, StrategySpec spec, StrategyContext context) {
        if (!CatalogStrategyIds.entries().contains(spec.strategyId())) {
            return new StrategyEvaluation(spec, context.asOf(), List.of(), List.of(), List.of());
        }
        return all(analysis, spec.with(Run.COUNTER, BigDecimal.ONE), context);
    }

    public static StrategyEvaluation all(StrategyAnalysis analysis, StrategySpec spec, StrategyContext context) {
        if (analysis instanceof StrategyEngine engine) return engine.scan(spec, context);
        // Any other implementation: step through the closes and collect what each evaluation hands out.
        BarSeries series = context.signalBars().until(context.asOf());
        List<Candle> candles = series.closedCandles();
        Instant[] closedAt = Run.closeTimes(candles, series);
        Map<ObservationId, Observation> known = new LinkedHashMap<>();
        List<StrategySignal> signals = new ArrayList<>();
        StrategyEvaluation last = null;
        for (Instant at : closedAt) {
            last = analysis.evaluate(spec, new StrategyContext(context.signalBars(), context.dailyBars(), context.plan(),
                    context.position(), List.copyOf(known.values()), context.calendar(), at));
            last.observations().forEach(observation -> known.put(observation.id(), observation));
            signals.addAll(last.signals());
        }
        return last == null ? analysis.evaluate(spec, context)
                : new StrategyEvaluation(spec, context.asOf(), last.observations(), signals, last.findings());
    }
}
