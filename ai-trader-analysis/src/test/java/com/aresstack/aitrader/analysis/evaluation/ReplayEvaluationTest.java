package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.ShadowPosition;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Replay, virtual fills and the shadow portfolio, including acceptance cases B10 and B11. */
class ReplayEvaluationTest {
    private static final Instant FIRST = Instant.parse("2026-01-05T08:00:00Z");
    private static final String LISTING = TradingFixtures.UNDERLYING_LISTING.id().value();
    /**
     * Close crosses above 102 on bar 2, so the entry fills at the open of bar 3 (104). Bar 5
     * closes below 99, so a stop sells at the open of bar 6 (97).
     */
    private static final String[][] PATH = {
            {"100", "101", "99", "100"}, {"100", "101", "99", "100"}, {"100", "104", "100", "103"}, {"104", "106", "103", "105"},
            {"105", "107", "104", "106"}, {"106", "106", "97", "98"}, {"97", "98", "95", "96"}, {"96", "97", "95", "96"}};

    private final TestMarket market = new TestMarket();
    private final RunStore store = RunStore.inMemory();
    private final MutableClock clock = new MutableClock(TradingFixtures.NOW);
    private final List<TradePlan> plans = new ArrayList<>();
    private CostPlanning costs = TestMarket.flatFee("1");
    private CurrencyRates rates = CurrencyRates.none();

    /** A clock a test can move forward. */
    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return TradingFixtures.ZONE; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private Evaluation evaluation(RunStore runs) {
        TradePlans tradePlans = new TradePlans() {
            @Override public TradePlan open(InstrumentRef underlyingInstrument, Thesis thesis, TradePlan.OpenedFrom from) { throw new UnsupportedOperationException(); }
            @Override public TradePlan revise(PlanId id, PlanChange change, String reason) { throw new UnsupportedOperationException(); }
            @Override public Optional<TradePlan> plan(PlanId id) { return plans.stream().filter(plan -> plan.id().equals(id)).findFirst(); }
            @Override public List<TradePlan> plans() { return List.copyOf(plans); }
            @Override public Subscription onChange(Consumer<TradePlan> listener) { return () -> { }; }
        };
        return new ReplayEvaluation(TradingEnvironment.forTest(TradingMode.DEMO, clock), runs, market, costs,
                DerivativeAnalysis.unavailable("test"), new TestStrategies(), tradePlans, TradeHistory.unavailable("test"), rates);
    }

    private static List<Candle> candles(String[][] rows) {
        return TradingFixtures.candles(FIRST, AggregationPeriod.ONE_DAY, rows);
    }

    private static Instant barStart(int index) {
        return FIRST.plus(Duration.ofDays(index));
    }

    private static StrategySpec entry() {
        return TestStrategies.spec(TestStrategies.CROSS_UP, Map.of("above", "102"));
    }

    private static StrategySpec stop() {
        return TestStrategies.spec(TestStrategies.STOP, Map.of("below", "99"));
    }

    private static RunSpec spec(RunSpec.Kind kind, StrategySpec entry, List<StrategySpec> exits, Instant testTo, String variant) {
        return new RunSpec(kind, RunSpec.ResearchQuestion.TIMING, variant, LISTING, entry, exits, null, null, FIRST, testTo,
                Money.eur("1000"), "buy-and-hold", BigDecimal.ZERO, TradingFixtures.TARIFF_VERSION, "", RunSpec.SizeRule.FIXED_BUDGET);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    // ── Fills and results ───────────────────────────────────────

    @Test void anEntryFillsOnTheBarAfterItsConfirmationAndAnExitOnTheBarAfterItsSignal() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        Evaluation evaluation = evaluation(store);

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, ""));

        assertEquals(SimulationRun.State.FINISHED, run.state());
        List<SimulatedTrade> trades = evaluation.trades(run.id());
        assertEquals(1, trades.size());
        SimulatedTrade trade = trades.get(0);
        VirtualFill buy = trade.entries().get(0);
        assertEquals(VirtualFill.Certainty.FILLED, buy.certainty());
        assertEquals(barStart(3), buy.time());
        assertAmount("104", buy.price());
        // 1,000 EUR buy nine pieces at 104 plus 1 EUR fee.
        assertAmount("9", buy.quantity());
        VirtualFill sale = trade.exits().get(0);
        assertEquals(barStart(6), sale.time());
        assertAmount("97", sale.price());
        assertEquals(OrderIntent.RISK_EXIT, sale.intent());
        assertEquals(SimulatedTrade.Outcome.LOSS, trade.outcome());
        assertTrue(Money.eur("-65").sameValue(trade.result().orElseThrow()));
        // Lowest low and highest high of bars 3 to 5 against the entry at 104.
        assertEquals(new BigDecimal("-6.73"), trade.maxAdversePercent().orElseThrow());
        assertEquals(new BigDecimal("2.88"), trade.maxFavourablePercent().orElseThrow());
        assertTrue(trade.observation().isPresent());

        PerformanceReport report = evaluation.report(run.id());
        assertEquals(PerformanceReport.Origin.SIMULATED, report.origin());
        assertEquals(Optional.of(run.id()), report.run());
        assertEquals(1, report.losses());
        assertTrue(Money.eur("-65").sameValue(report.netProfit()));
        assertTrue(Money.eur("937").sameValue(report.capitalBound().orElseThrow()));
        // Buy and hold from the first open at 100 to the last close at 96.
        assertTrue(Money.eur("-40").sameValue(report.benchmark().orElseThrow()));
    }

    @Test void slippageWorsensBothSides() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        Evaluation evaluation = evaluation(store);
        RunSpec base = spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, "");
        RunSpec slipped = new RunSpec(base.kind(), base.question(), base.variant(), base.listingId(), base.entry(), base.exits(), null, null,
                base.testFrom(), null, base.initialCapital(), base.benchmark(), new BigDecimal("0.5"), base.feeProfile(), "", base.sizeRule());

        SimulatedTrade trade = evaluation.trades(evaluation.start(slipped).id()).get(0);

        assertAmount("104.52", trade.entries().get(0).price());
        assertAmount("96.515", trade.exits().get(0).price());
        assertNotEquals(ReplayEvaluation.idOf(base), ReplayEvaluation.idOf(slipped));
    }

    @Test void withAnUnknownFeeThereIsNoNetResultAndNoWin() {
        costs = TestMarket.flatFee(null);
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        Evaluation evaluation = evaluation(store);

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, ""));

        SimulatedTrade trade = evaluation.trades(run.id()).get(0);
        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertEquals(Optional.empty(), trade.result());
        assertTrue(Finding.contains(trade.findings(), Finding.Codes.FEE_UNKNOWN));
        PerformanceReport report = evaluation.report(run.id());
        assertEquals(0, report.decided());
        assertTrue(Finding.contains(report.findings(), Finding.Codes.FILL_INDETERMINATE));
    }

    // ── B10 ─────────────────────────────────────────────────────

    @Test void b10AHighAboveTheSellLimitWithoutProvenBidVolumeIsNoFill() {
        // Bar 4 trades up to 111, above the target of 110, and closes back at 106.
        String[][] path = PATH.clone();
        path[4] = new String[] {"105", "111", "104", "106"};
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(path));
        StrategySpec withTarget = TestStrategies.spec(TestStrategies.CROSS_UP, Map.of("above", "102", "target", "110"));
        Evaluation evaluation = evaluation(store);

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, withTarget, List.of(stop()), null, ""));

        SimulatedTrade trade = evaluation.trades(run.id()).get(0);
        VirtualFill limit = trade.exits().get(0);
        assertEquals(VirtualFill.Certainty.INDETERMINATE, limit.certainty());
        assertEquals(OrderIntent.PROFIT_TARGET, limit.intent());
        assertEquals(null, limit.price());
        assertTrue(Finding.contains(limit.findings(), Finding.Codes.FILL_INDETERMINATE));
        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertEquals(Optional.empty(), trade.result());
        // Without the fill the stop sells at 97; with it nine pieces would have gone at 110.
        assertTrue(Money.eur("-65").sameValue(trade.conservative().orElseThrow()));
        assertTrue(Money.eur("52").sameValue(trade.favourable().orElseThrow()));
        PerformanceReport report = evaluation.report(run.id());
        assertEquals(0, report.wins() + report.losses());
        assertEquals(0, report.netProfit().signum());
    }

    @Test void b10ABidSeriesWithVolumeAtTheLimitDoesFill() {
        String[][] path = PATH.clone();
        path[4] = new String[] {"105", "111", "104", "106"};
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(path));
        StrategySpec bid = TestStrategies.spec(TestStrategies.CROSS_UP, Map.of("above", "102", "target", "110"), StrategySpec.PriceKind.BID);

        Evaluation evaluation = evaluation(store);
        SimulatedTrade trade = evaluation.trades(evaluation.start(spec(RunSpec.Kind.REPLAY, bid, List.of(stop()), null, "")).id()).get(0);

        assertEquals(SimulatedTrade.Outcome.WIN, trade.outcome());
        assertEquals(VirtualFill.Certainty.FILLED, trade.exits().get(0).certainty());
        assertAmount("110", trade.exits().get(0).price());
        assertTrue(Money.eur("52").sameValue(trade.result().orElseThrow()));
    }

    @Test void b10WithoutALaterPriceThereIsNoFillAndNoCoverage() {
        // The series ends with the confirming bar: nothing after it can fill an order or show a move.
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(new String[][] {PATH[0], PATH[1], PATH[2]}));
        Evaluation evaluation = evaluation(store);

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, ""));

        SimulatedTrade trade = evaluation.trades(run.id()).get(0);
        assertEquals(SimulatedTrade.Outcome.NO_ENTRY, trade.outcome());
        assertTrue(trade.entries().isEmpty());
        assertTrue(Finding.contains(trade.findings(), ReplayMarket.NO_FOLLOWING_PRICE));
        assertEquals(Optional.empty(), trade.maxAdversePercent());
        assertEquals(Optional.empty(), trade.maxFavourablePercent());
        assertEquals(1, evaluation.report(run.id()).skippedSignals());
        assertTrue(ReplayMarket.excursion(TradingFixtures.series(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH)),
                barStart(8), null, new BigDecimal("104"), List.of()).isEmpty());
    }

    @Test void aSeriesWithKnownGapsFillsNothingForSure() {
        market.gaps = true;
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        Evaluation evaluation = evaluation(store);

        SimulatedTrade trade = evaluation.trades(evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, "")).id()).get(0);

        assertEquals(VirtualFill.Certainty.INDETERMINATE, trade.entries().get(0).certainty());
        assertEquals(SimulatedTrade.Outcome.NO_ENTRY, trade.outcome());
    }

    // ── B11 ─────────────────────────────────────────────────────

    @Test void b11LaterCandlesAndLaterNewsDoNotChangeEarlierDecisions() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        plans.add(plan(ThesisState.ACTIVE, FIRST.minus(Duration.ofDays(1))));
        Instant cutOff = barStart(5);
        RunSpec spec = spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), cutOff, "plan=PLAN-1");
        Evaluation evaluation = evaluation(store);
        SimulationRun first = evaluation.start(spec);
        List<SimulatedTrade> decided = evaluation.trades(first.id());
        assertEquals(SimulatedTrade.Outcome.OPEN, decided.get(0).outcome());
        assertEquals(barStart(3), decided.get(0).entries().get(0).time());

        // The future is rewritten: other candles from bar 5 on, and a refutation that is entered later.
        String[][] rewritten = PATH.clone();
        rewritten[5] = new String[] {"106", "140", "106", "139"};
        rewritten[6] = new String[] {"139", "150", "60", "70"};
        rewritten[7] = new String[] {"70", "71", "50", "55"};
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(rewritten));
        plans.set(0, plans.get(0).with(version(2, ThesisState.REFUTED, barStart(6))));

        // The stored run is returned as it was decided.
        SimulationRun again = evaluation.start(spec);
        assertEquals(first, again);
        assertEquals(decided, evaluation.trades(again.id()));
        // Even a recalculation from nothing sees the same world up to the cut-off.
        Evaluation fresh = evaluation(RunStore.inMemory());
        assertEquals(decided, fresh.trades(fresh.start(spec).id()));
        // Changed parameters are a new run with a new id; the old one stays.
        RunSpec changed = spec(RunSpec.Kind.REPLAY, entry().with("above", new BigDecimal("101")), List.of(stop()), cutOff, "plan=PLAN-1");
        SimulationRun other = evaluation.start(changed);
        assertNotEquals(first.id(), other.id());
        assertEquals(2, evaluation.runs().size());
        assertEquals(decided, evaluation.trades(first.id()));
    }

    @Test void b11ARefutationThatExistedAtTheSignalPreventsTheEntryALaterOneDoesNot() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        plans.add(plan(ThesisState.ACTIVE, FIRST.minus(Duration.ofDays(1))).with(version(2, ThesisState.REFUTED, barStart(2))));
        Evaluation evaluation = evaluation(store);

        SimulationRun refuted = evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, "plan=PLAN-1"));

        SimulatedTrade skipped = evaluation.trades(refuted.id()).get(0);
        assertEquals(SimulatedTrade.Outcome.NO_ENTRY, skipped.outcome());
        assertTrue(Finding.contains(skipped.findings(), Finding.Codes.THESIS_REFUTED));
        assertEquals(Optional.of(new PlanId("PLAN-1")), skipped.planId());
        // Missed: from the signal close at 103 up to the later high of 107.
        assertEquals(new BigDecimal("3.88"), skipped.missedMovePercent().orElseThrow());
        assertEquals(1, evaluation.report(refuted.id()).skippedSignals());

        plans.set(0, plan(ThesisState.ACTIVE, FIRST.minus(Duration.ofDays(1))).with(version(2, ThesisState.REFUTED, barStart(4))));
        Evaluation later = evaluation(RunStore.inMemory());
        SimulatedTrade entered = later.trades(later.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, "plan=PLAN-1")).id()).get(0);
        assertEquals(barStart(3), entered.entries().get(0).time());
    }

    @Test void b11AShadowRunContinuesWithoutRepeatingOrChangingWhatItDecided() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        RunSpec spec = new RunSpec(RunSpec.Kind.LIVE_SHADOW, null, "", LISTING, entry(), List.of(stop()), null, null, FIRST, null,
                Money.eur("1000"), "", BigDecimal.ZERO, "", "", RunSpec.SizeRule.FIXED_BUDGET);
        clock.now = barStart(3).plus(Duration.ofHours(1));
        Evaluation evaluation = evaluation(store);

        // Bar 2 has confirmed; bar 3 is not finished, so nothing is filled yet.
        SimulationRun started = evaluation.start(spec);
        assertEquals(SimulationRun.State.RUNNING, started.state());
        assertTrue(evaluation.trades(started.id()).isEmpty());

        clock.now = barStart(5).plus(Duration.ofHours(1));
        evaluation.start(spec);
        List<SimulatedTrade> open = evaluation.trades(started.id());
        assertEquals(1, open.size());
        assertEquals(SimulatedTrade.Outcome.OPEN, open.get(0).outcome());
        VirtualFill entryFill = open.get(0).entries().get(0);

        // Restart without new data: the same events produce nothing new.
        Evaluation restarted = evaluation(store);
        restarted.start(spec);
        restarted.start(spec);
        assertEquals(open, restarted.trades(started.id()));
        assertEquals(1, restarted.runs().size());

        clock.now = barStart(8).plus(Duration.ofHours(1));
        restarted.start(spec);
        List<SimulatedTrade> closed = restarted.trades(started.id());
        assertEquals(1, closed.size());
        assertEquals(entryFill, closed.get(0).entries().get(0));
        assertEquals(SimulatedTrade.Outcome.LOSS, closed.get(0).outcome());
        assertTrue(Money.eur("-65").sameValue(closed.get(0).result().orElseThrow()));
    }

    // ── Signals that open nothing ───────────────────────────────

    @Test void aSignalWhileCapitalIsBoundIsCountedAndOpensNoSecondPosition() {
        // Close falls back to 101 and crosses 102 again while the first position is still open.
        String[][] path = {PATH[0], PATH[1], PATH[2], PATH[3], {"105", "105", "100", "101"}, {"101", "105", "101", "104"},
                {"104", "106", "103", "105"}, {"105", "106", "104", "105"}};
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(path));
        Evaluation evaluation = evaluation(store);

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, ""));

        List<SimulatedTrade> trades = evaluation.trades(run.id());
        assertEquals(2, trades.size());
        assertEquals(1, trades.stream().filter(trade -> trade.outcome() == SimulatedTrade.Outcome.OPEN).count());
        SimulatedTrade skipped = trades.stream().filter(trade -> trade.outcome() == SimulatedTrade.Outcome.NO_ENTRY).findFirst().orElseThrow();
        assertTrue(Finding.contains(skipped.findings(), SignalReplay.CAPITAL_BOUND));
        assertEquals(1, evaluation.report(run.id()).skippedSignals());
    }

    @Test void aDiscardedObservationIsKeptWithTheMoveItMissed() {
        String[][] path = {PATH[0], PATH[1], {"100", "100", "94", "95"}, {"95", "99", "95", "98"}, {"98", "101", "97", "100"}};
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(path));
        StrategySpec watching = TestStrategies.spec(TestStrategies.CROSS_UP, Map.of("above", "102", "discardBelow", "96"));
        Evaluation evaluation = evaluation(store);

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, watching, List.of(), null, ""));

        SimulatedTrade missed = evaluation.trades(run.id()).get(0);
        assertEquals(SimulatedTrade.Outcome.NO_ENTRY, missed.outcome());
        // From the close of 95 to the later high of 101.
        assertEquals(new BigDecimal("6.32"), missed.missedMovePercent().orElseThrow());
    }

    @Test void ofTwoExitSignalsTheRiskExitWinsAndTheOtherIsNamed() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        StrategySpec take = TestStrategies.spec(TestStrategies.TAKE, Map.of("above", "90"));
        StrategySpec alwaysStop = TestStrategies.spec(TestStrategies.STOP, Map.of("below", "200"));
        Evaluation evaluation = evaluation(store);

        SimulatedTrade trade = evaluation.trades(evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(take, alwaysStop), null, "")).id()).get(0);

        assertEquals(1, trade.exits().size());
        assertEquals(OrderIntent.RISK_EXIT, trade.exits().get(0).intent());
        assertEquals(barStart(4), trade.exits().get(0).time());
        assertTrue(Finding.contains(trade.findings(), SignalReplay.SIGNAL_DISPLACED));
    }

    // ── Runs, export, shadow portfolio ──────────────────────────

    @Test void aPlansProductIsTradedOnlyOnceThePlanNamedIt() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        market.bars(TradingFixtures.PRODUCT_LISTING, AggregationPeriod.ONE_DAY, candles(new String[][] {
                {"2", "2", "2", "2"}, {"2", "2", "2", "2"}, {"2", "2.1", "2", "2.1"}, {"2.2", "2.3", "2.1", "2.2"},
                {"2.2", "2.4", "2.2", "2.3"}, {"2.3", "2.3", "1.6", "1.7"}, {"1.6", "1.7", "1.5", "1.6"}, {"1.6", "1.6", "1.5", "1.5"}}));
        // The signal confirms with the close of bar 2. This plan names the product only on bar 4.
        plans.add(plan(ThesisState.ACTIVE, FIRST.minus(Duration.ofDays(1))).with(withProduct(version(2, ThesisState.ACTIVE, barStart(4)))));
        Evaluation late = evaluation(store);
        SimulationRun tooEarly = late.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(), null, ""));
        SimulatedTrade skipped = late.trades(tooEarly.id()).get(0);
        assertEquals(SimulatedTrade.Outcome.NO_ENTRY, skipped.outcome());
        assertTrue(Finding.contains(skipped.findings(), SignalReplay.PRODUCT_NOT_CHOSEN));

        plans.clear();
        plans.add(new TradePlan(new PlanId("PLAN-2"), Optional.of(TradingFixtures.UNDERLYING_ID), TradingFixtures.UNDERLYING, TradingMode.DEMO,
                TradePlan.OpenedFrom.CHART, List.of(withProduct(version(1, ThesisState.ACTIVE, FIRST.minus(Duration.ofDays(1)))))));
        Evaluation chosen = evaluation(RunStore.inMemory());
        SimulationRun run = chosen.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(), null, ""));
        VirtualFill buy = chosen.trades(run.id()).get(0).entries().get(0);
        // The product's open of bar 3, not the underlying's 104.
        assertAmount("2.2", buy.price());
        assertAmount("454", buy.quantity());
    }

    @Test void termsThePlanCorrectedLaterDoNotReachBackToAnEarlierEntry() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        market.bars(TradingFixtures.PRODUCT_LISTING, AggregationPeriod.ONE_DAY, candles(new String[][] {
                {"2", "2", "2", "2"}, {"2", "2", "2", "2"}, {"2", "2.1", "2", "2.1"}, {"2.2", "2.3", "2.1", "2.2"},
                {"2.2", "2.4", "2.2", "2.3"}, {"2.3", "2.3", "2.2", "2.2"}, {"2.2", "2.3", "2.2", "2.2"}, {"2.2", "2.2", "2.2", "2.2"}}));
        // Version 1 freezes terms that run until June. Version 2, written on bar 6, states a valuation day of 6 January,
        // which lies before the signal of bar 2.
        PlanVersion first = withTerms(version(1, ThesisState.ACTIVE, FIRST.minus(Duration.ofDays(1))), LocalDate.of(2026, 6, 19));
        PlanVersion corrected = withTerms(version(2, ThesisState.ACTIVE, barStart(6)), LocalDate.of(2026, 1, 6));
        plans.add(new TradePlan(new PlanId("PLAN-3"), Optional.of(TradingFixtures.UNDERLYING_ID), TradingFixtures.UNDERLYING, TradingMode.DEMO,
                TradePlan.OpenedFrom.CHART, List.of(first, corrected)));
        Evaluation evaluation = evaluation(store);

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(), null, ""));

        SimulatedTrade trade = evaluation.trades(run.id()).get(0);
        // Bought on bar 3 under the terms known then, and still held: the later version neither prevents the entry nor ends the position.
        assertAmount("2.2", trade.entries().get(0).price());
        assertEquals(SimulatedTrade.Outcome.OPEN, trade.outcome());
        assertTrue(trade.exits().isEmpty());
    }

    private static PlanVersion withTerms(PlanVersion version, LocalDate valuation) {
        return new PlanVersion(version.number(), version.createdAt(), "Produkt gewählt", version.thesis(), version.state(), "",
                Optional.of(TradingFixtures.PRODUCT), Optional.of(com.aresstack.aitrader.adapter.demo.trading.derivative.DerivativeFixtures
                .discountCall(TradingFixtures.PRODUCT.instrumentId(), "90", "110", valuation)), Optional.empty(), Optional.empty(), List.of(), null, "1.0.0");
    }

    private static PlanVersion withProduct(PlanVersion version) {
        return new PlanVersion(version.number(), version.createdAt(), "Produkt gewählt", version.thesis(), version.state(), "",
                Optional.of(TradingFixtures.PRODUCT), Optional.empty(), Optional.empty(), Optional.empty(), List.of(), null, "1.0.0");
    }

    @Test void anInvalidSpecOrAnUnknownListingFailsTheRunWithAReason() {
        Evaluation evaluation = evaluation(store);
        SimulationRun unknownStrategy = evaluation.start(spec(RunSpec.Kind.REPLAY, TestStrategies.spec("nope", Map.of()), List.of(), null, ""));
        assertEquals(SimulationRun.State.FAILED, unknownStrategy.state());
        assertTrue(Finding.contains(evaluation.report(unknownStrategy.id()).findings(), "STRATEGY_UNKNOWN"));

        RunSpec base = spec(RunSpec.Kind.REPLAY, entry(), List.of(), null, "");
        SimulationRun unknownListing = evaluation.start(new RunSpec(base.kind(), base.question(), "", "NOPE.XETRA", base.entry(), List.of(), null, null,
                FIRST, null, base.initialCapital(), "", BigDecimal.ZERO, "", "", base.sizeRule()));
        assertEquals(SimulationRun.State.FAILED, unknownListing.state());
        assertTrue(Finding.contains(evaluation.report(unknownListing.id()).findings(), ReplayEvaluation.LISTING_UNKNOWN));
    }

    @Test void theExportCarriesModelRuleAndParameterVersionsInEveryRow() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        Evaluation evaluation = evaluation(store);
        RunSpec spec = spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, "");
        SimulationRun run = evaluation.start(spec);

        CsvTable table = evaluation.export(run.id());

        assertEquals(2, table.rows().size());
        int rule = table.headers().indexOf("Regelversion");
        int parameters = table.headers().indexOf("Parameterversion");
        int contract = table.headers().indexOf("Vertragsversion");
        int fees = table.headers().indexOf("Gebührenprofil");
        for (int row = 0; row < table.rows().size(); row++) {
            assertEquals(table.headers().size(), table.rows().get(row).size());
            assertEquals(run.id().value(), table.value(row, 0));
            assertEquals("1", table.value(row, rule));
            assertEquals(spec.entry().parameterVersion(), table.value(row, parameters));
            assertEquals(TradingContracts.VERSION, table.value(row, contract));
            assertEquals(TradingFixtures.TARIFF_VERSION, table.value(row, fees));
        }
        assertEquals("BUY", table.value(0, table.headers().indexOf("Seite")));
        assertEquals("-65", table.value(1, table.headers().indexOf("Ergebnis")));
    }

    @Test void theShadowPortfolioValuesOpenPiecesAtAFreshBidOnly() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(new String[][] {PATH[0], PATH[1], PATH[2], PATH[3], PATH[4]}));
        RunSpec spec = new RunSpec(RunSpec.Kind.LIVE_SHADOW, null, "", LISTING, entry(), List.of(stop()), null, null, FIRST, null,
                Money.eur("1000"), "", BigDecimal.ZERO, "", "", RunSpec.SizeRule.FIXED_BUDGET);
        Evaluation evaluation = evaluation(store);
        evaluation.start(spec);
        // A replay of the same strategy is no part of the parallel portfolio.
        evaluation.start(spec(RunSpec.Kind.REPLAY, entry(), List.of(stop()), null, ""));

        market.quote(TradingFixtures.quote(TradingFixtures.UNDERLYING_LISTING, "105.50", "105.70"));
        List<ShadowPosition> positions = evaluation.shadowPortfolio();
        assertEquals(1, positions.size());
        ShadowPosition position = positions.get(0);
        assertAmount("9", position.quantity());
        assertTrue(Money.eur("937").sameValue(position.cost()));
        assertTrue(Money.eur("949.50").sameValue(position.valueAtBid().orElseThrow()));
        assertEquals(Optional.empty(), position.realised());
        assertEquals(OrderDraft.Side.BUY, position.fills().get(0).side());

        market.quote(TradingFixtures.staleQuote(TradingFixtures.UNDERLYING_LISTING, "105.50", "105.70"));
        assertEquals(Optional.empty(), evaluation.shadowPortfolio().get(0).valueAtBid());
    }

    @Test void aCancelledShadowRunIsNotContinued() {
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, candles(PATH));
        RunSpec spec = new RunSpec(RunSpec.Kind.LIVE_SHADOW, null, "", LISTING, entry(), List.of(stop()), null, null, FIRST, null,
                Money.eur("1000"), "", BigDecimal.ZERO, "", "", RunSpec.SizeRule.FIXED_BUDGET);
        clock.now = barStart(5).plus(Duration.ofHours(1));
        Evaluation evaluation = evaluation(store);
        SimulationRun run = evaluation.start(spec);
        List<SimulatedTrade> before = evaluation.trades(run.id());

        evaluation.cancel(run.id());
        clock.now = barStart(8).plus(Duration.ofHours(1));

        assertEquals(SimulationRun.State.CANCELLED, evaluation.start(spec).state());
        assertEquals(before, evaluation.trades(run.id()));
    }

    // ── Plans ───────────────────────────────────────────────────

    private static TradePlan plan(ThesisState state, Instant createdAt) {
        return new TradePlan(new PlanId("PLAN-1"), Optional.of(TradingFixtures.UNDERLYING_ID), TradingFixtures.UNDERLYING, TradingMode.DEMO,
                TradePlan.OpenedFrom.CHART, List.of(version(1, state, createdAt)));
    }

    private static PlanVersion version(int number, ThesisState state, Instant createdAt) {
        Thesis thesis = TradingFixtures.thesis();
        Thesis undated = new Thesis(thesis.event(), thesis.publishedAt(), thesis.noticedAt(), thesis.source(), thesis.overreaction(),
                thesis.persistingAssumption(), thesis.invalidation(), thesis.counterArguments(), thesis.direction(), thesis.expectedMovePercent(),
                thesis.targetPrice(), null, thesis.marketRegime(), thesis.maxHoldingDays(), thesis.origin());
        return new PlanVersion(number, createdAt, number == 1 ? "" : "Prognose gesenkt", undated, state, "", Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), List.of(), null, "1.0.0");
    }
}
