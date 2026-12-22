package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Shared set-up of the strategy tests: one engine, the fixtures and short ways to build a context. */
final class Scenario {
    static final StrategyEngine ENGINE = new StrategyEngine(new Ta4jIndicatorEngine());

    private BarSeries bars;
    private BarSeries daily;
    private TradePlan plan;
    private StrategyContext.Position position;
    private List<Observation> known = List.of();

    private Scenario(BarSeries bars) {
        this.bars = bars;
    }

    static Scenario on(String[][] rows) {
        return new Scenario(StrategyFixtures.series(rows));
    }

    static Scenario on(BarSeries bars) {
        return new Scenario(bars);
    }

    /** Daily bars from Monday 2026-03-02, one per calendar day. */
    static Scenario daily(String[][] rows) {
        Instant first = Instant.parse("2026-03-02T00:00:00Z");
        return new Scenario(TradingFixtures.series(TradingFixtures.PRODUCT_LISTING, AggregationPeriod.ONE_DAY,
                TradingFixtures.candles(first, AggregationPeriod.ONE_DAY, rows)));
    }

    Scenario daily(BarSeries series) {
        daily = series;
        return this;
    }

    Scenario plan(TradePlan value) {
        plan = value;
        return this;
    }

    Scenario position(Instant entryTime, String entryPrice, String quantity) {
        BigDecimal price = new BigDecimal(entryPrice);
        BigDecimal pieces = quantity == null ? null : new BigDecimal(quantity);
        position = new StrategyContext.Position(entryTime, price, pieces, pieces == null ? null : price.multiply(pieces));
        return this;
    }

    Scenario known(List<Observation> observations) {
        known = observations;
        return this;
    }

    /** The series with its last bar still running. */
    Scenario lastBarUnfinished() {
        List<Bar> all = new ArrayList<>(bars.bars());
        Candle last = all.remove(all.size() - 1).candle();
        all.add(new Bar(last, false, 0));
        bars = new BarSeries(bars.listing(), bars.period(), bars.zone(), all, bars.source(), bars.quality(), bars.loadedAt(), bars.gaps());
        return this;
    }

    Scenario quality(DataQuality quality) {
        bars = new BarSeries(bars.listing(), bars.period(), bars.zone(), bars.bars(), bars.source(), quality, bars.loadedAt(), bars.gaps());
        return this;
    }

    BarSeries bars() {
        return bars;
    }

    /** Close of the last bar of the series. */
    Instant end() {
        Candle last = bars.bars().get(bars.bars().size() - 1).candle();
        return last.time().plus(BarSeries.nominal(bars.period()));
    }

    StrategyContext at(Instant asOf) {
        return new StrategyContext(bars, Optional.ofNullable(daily), Optional.ofNullable(plan), Optional.ofNullable(position), known,
                TradingFixtures.calendar(), asOf);
    }

    StrategyEvaluation evaluate(StrategySpec spec) {
        return ENGINE.evaluate(spec, at(end()));
    }

    StrategyEvaluation evaluate(StrategySpec spec, Instant asOf) {
        return ENGINE.evaluate(spec, at(asOf));
    }

    /** The defaults of a strategy on the interval of the fixtures. */
    static StrategySpec spec(String strategyId) {
        return spec(strategyId, StrategyFixtures.INTERVAL);
    }

    static StrategySpec spec(String strategyId, AggregationPeriod interval) {
        StrategySpec defaults = ENGINE.defaults(strategyId).orElseThrow();
        return new StrategySpec(defaults.strategyId(), defaults.ruleVersion(), defaults.parameters(), interval, defaults.priceKind());
    }

    static StrategySpec with(StrategySpec spec, String key, String value) {
        return spec.with(key, new BigDecimal(value));
    }

    static boolean has(StrategyEvaluation evaluation, String code) {
        return Finding.contains(evaluation.findings(), code);
    }

    static Observation only(StrategyEvaluation evaluation) {
        if (evaluation.observations().size() != 1) throw new AssertionError("Expected one observation: " + evaluation.observations());
        return evaluation.observations().get(0);
    }

    static Instant minutesAfter(Instant instant, int minutes) {
        return instant.plus(Duration.ofMinutes(minutes));
    }
}
