package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.strategy.StrategyEngine;
import com.aresstack.aitrader.analysis.strategy.StrategyModule;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every chart strategy of the catalogue runs through the replay like the strategies before it:
 * on the same bars, with the same capital and the same costs, so their results can be compared.
 * Entry and exit are the real rules of the strategy package.
 */
class CatalogStrategiesReplayTest {
    private static final String UNDERLYING = TradingFixtures.UNDERLYING_LISTING.id().value();
    private static final String PRODUCT = TradingFixtures.PRODUCT_LISTING.id().value();
    /** Two lows at one level and the rise out of them, then two highs and the fall: bars and way of each leg. */
    private static final double[][] FORMATIONS = {{6, 5}, {20, -20}, {8, 6}, {8, -6}, {14, 12}, {10, 8}, {8, -6}, {8, 6}, {14, -14}, {10, 9}};
    /** Bars of the irregular part after them. */
    private static final int BARS = 300;

    private final TestMarket market = new TestMarket();
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO,
            Clock.fixed(StrategyFixtures.START.plus(Duration.ofDays(30)), TradingFixtures.ZONE));
    private final CostPlanning costs = CostModule.create(environment, TradingFixtures::tariff);
    private final StrategyAnalysis strategies = StrategyModule.create(environment, new Ta4jIndicatorEngine());
    private Evaluation evaluation;

    static List<String> entries() {
        return CatalogStrategyIds.entries();
    }

    @BeforeEach void wire() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, StrategyFixtures.INTERVAL,
                TradingFixtures.candles(StrategyFixtures.START, StrategyFixtures.INTERVAL, path(100, 1)));
        market.bars(TradingFixtures.PRODUCT_LISTING, StrategyFixtures.INTERVAL,
                TradingFixtures.candles(StrategyFixtures.START, StrategyFixtures.INTERVAL, path(2, 0.02)));
        market.sheet(sheet());
        evaluation = evaluation(TestMarket.flatFee("4.90"));
    }

    private Evaluation evaluation(CostPlanning fees) {
        return evaluation(fees, strategies);
    }

    private Evaluation evaluation(CostPlanning fees, StrategyAnalysis rules) {
        return new ReplayEvaluation(environment, RunStore.inMemory(), market, fees, DerivativeModule.create(environment, fees),
                rules, TradePlans.unavailable("test"), TradeHistory.unavailable("test"), CurrencyRates.none());
    }

    /** The demo discount call, valued long after the run, so the demo tariff knows its issuer and group. */
    private static ProductSheet sheet() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Typ", "Discount Call");
        fields.put("Basiswert", TradingFixtures.UNDERLYING.name());
        fields.put("Basispreis", "90,00 EUR");
        fields.put("Cap", "110,00 EUR");
        fields.put("Bezugsverhältnis", "0,1");
        fields.put("Bewertungstag", "19.06.2026");
        fields.put("Währung", "EUR");
        fields.put("Emittent", TradingFixtures.ISSUER);
        return new ProductSheet(TradingFixtures.PRODUCT, fields, TradingFixtures.SOURCE, "", TradingFixtures.NOW);
    }

    /**
     * A fixed path: a double bottom and a double top, then swings, trends, gaps and bars inside and around
     * their predecessor, so that every rule of the catalogue finds both of its signals in it.
     */
    private static String[][] path(double start, double unit) {
        Random random = new Random(37);
        List<String[]> rows = new ArrayList<>();
        double close = start;
        for (double[] leg : FORMATIONS) {
            for (int i = 0; i < leg[0]; i++) {
                double next = close + leg[1] / leg[0] * unit;
                rows.add(new String[] {text(close), text(Math.max(close, next) + 0.2 * unit), text(Math.min(close, next) - 0.2 * unit), text(next)});
                close = next;
            }
        }
        for (int i = 0; i < BARS; i++) {
            double wave = Math.sin(i / 9.0) * 0.9 + Math.sin(i / 41.0) * 0.5;
            double gap = i % 7 == 3 ? (random.nextDouble() - 0.5) * 0.8 : 0;
            double open = close + gap * unit;
            double next = open + (wave * 0.35 + (random.nextDouble() - 0.5) * 1.6) * unit;
            double reach = (i % 5 == 0 ? 0.05 : 0.3 + random.nextDouble() * 0.9) * unit;
            double high = Math.max(open, next) + reach;
            double low = Math.max(unit * 0.1, Math.min(open, next) - reach);
            rows.add(new String[] {text(open), text(high), text(low), text(next)});
            close = next;
        }
        return rows.toArray(String[][]::new);
    }

    private static String text(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).toPlainString();
    }

    private StrategySpec rule(String id) {
        StrategySpec base = strategies.defaults(id).orElseThrow(() -> new AssertionError("no defaults for " + id));
        return new StrategySpec(base.strategyId(), base.ruleVersion(), base.parameters(), StrategyFixtures.INTERVAL, base.priceKind());
    }

    private RunSpec spec(String variant, String entry, List<StrategySpec> exits) {
        return new RunSpec(RunSpec.Kind.REPLAY, RunSpec.ResearchQuestion.TIMING, variant, UNDERLYING, rule(entry), exits, null, null,
                StrategyFixtures.START, null, Money.eur("5000"), "", BigDecimal.ZERO, TradingFixtures.TARIFF_VERSION, "", RunSpec.SizeRule.FIXED_BUDGET);
    }

    private List<SimulatedTrade> entered(RunSpec spec) {
        SimulationRun run = evaluation.start(spec);
        assertEquals(SimulationRun.State.FINISHED, run.state(), () -> evaluation.report(run.id()).findings().toString());
        List<SimulatedTrade> entered = new ArrayList<>();
        for (SimulatedTrade trade : evaluation.trades(run.id())) {
            if (trade.outcome() != SimulatedTrade.Outcome.NO_ENTRY) entered.add(trade);
        }
        return entered;
    }

    private static List<SimulatedTrade> closed(List<SimulatedTrade> trades) {
        return trades.stream().filter(trade -> !trade.exits().isEmpty() && trade.outcome() != SimulatedTrade.Outcome.OPEN).toList();
    }

    private static Instant entry(SimulatedTrade trade) {
        return trade.entries().get(0).time();
    }

    private static Instant exit(SimulatedTrade trade) {
        return trade.exits().get(trade.exits().size() - 1).time();
    }

    @ParameterizedTest @MethodSource("entries")
    void aStrategyEntersAndLeavesOnItsOwnSignals(String id) {
        List<SimulatedTrade> trades = entered(spec("own-exit", id, List.of(rule(CatalogStrategyIds.exitOf(id)))));

        List<SimulatedTrade> closed = closed(trades);
        assertFalse(closed.isEmpty(), () -> id + " closed no trade: " + trades);
        for (SimulatedTrade trade : closed) {
            assertTrue(exit(trade).isAfter(entry(trade)), trade::toString);
            assertTrue(trade.result().isPresent(), () -> id + " has a closed trade without a result: " + trade);
        }
        // One position per run: a trade begins only after the one before it ended.
        for (int i = 1; i < trades.size(); i++) {
            SimulatedTrade before = trades.get(i - 1);
            assertFalse(before.exits().isEmpty(), () -> id + " entered again while a trade was open: " + trades);
            assertFalse(entry(trades.get(i)).isBefore(exit(before)), () -> id + ": " + trades);
        }
    }

    @ParameterizedTest @MethodSource("entries")
    void aStrategyCombinesWithAnExitOfAnotherKind(String id) {
        StrategySpec stop = rule(StrategyIds.E4_TIME_EXIT).with("days", BigDecimal.ONE).with("minMovePercent", new BigDecimal("500"));

        List<SimulatedTrade> trades = entered(spec("time-exit", id, List.of(stop)));

        assertFalse(closed(trades).isEmpty(), () -> id + " closed no trade: " + trades);
    }

    @ParameterizedTest @MethodSource("entries")
    void aStrategySignalsOnTheUnderlyingAndTradesTheProduct(String id) {
        // The product pays the demo tariff of its issuer and product group.
        evaluation = evaluation(costs);
        List<SimulatedTrade> trades = entered(spec("own-exit;product=" + PRODUCT, id, List.of(rule(CatalogStrategyIds.exitOf(id)))));

        List<SimulatedTrade> closed = closed(trades);
        assertFalse(closed.isEmpty(), () -> id + " closed no trade: " + trades);
        for (SimulatedTrade trade : closed) {
            // The product trades around 2, the underlying around 100.
            assertTrue(trade.entries().get(0).price().compareTo(BigDecimal.TEN) < 0, trade::toString);
            assertTrue(trade.result().isPresent(), trade::toString);
        }
    }

    @ParameterizedTest @MethodSource("entries")
    void theSameRunGivesTheSameTrades(String id) {
        RunSpec spec = spec("own-exit", id, List.of(rule(CatalogStrategyIds.exitOf(id))));

        List<SimulatedTrade> first = entered(spec);
        // A run that is already stored is returned as it is; only a new store makes the replay compute again.
        evaluation = evaluation(TestMarket.flatFee("4.90"));

        assertEquals(first, entered(spec));
    }

    /** A stored run is returned as it is, so it must not be mistaken for one with patterns recognised in another way. */
    @Test void aRunOnPatternsBelongsToTheStrictnessItWasStartedWith() {
        AtomicReference<PatternSettings> chart = new AtomicReference<>(PatternSettings.defaults());
        evaluation = evaluation(TestMarket.flatFee("4.90"), new StrategyEngine(new Ta4jIndicatorEngine(), chart::get));
        String id = CatalogStrategyIds.CANDLE_PATTERNS;
        RunSpec spec = spec("own-exit", id, List.of(rule(CatalogStrategyIds.exitOf(id))));

        SimulationRun normal = evaluation.start(spec);
        assertEquals(new BigDecimal("2"), normal.spec().entry().parameters().get("strictness"));
        assertEquals(new BigDecimal("2"), normal.spec().exits().get(0).parameters().get("strictness"));
        chart.set(PatternSettings.of(PatternStrictness.LOOSE));
        SimulationRun loose = evaluation.start(spec);
        assertNotEquals(normal.id(), loose.id());
        assertNotEquals(evaluation.trades(normal.id()), evaluation.trades(loose.id()));

        chart.set(PatternSettings.defaults());
        assertEquals(normal.id(), evaluation.start(spec).id());
        assertEquals(2, evaluation.runs().size());
    }
}
