package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures.closeOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** S1 to S5: each rule with a confirming, a non-confirming and an incomplete case; B01 to B03. */
class EntryRulesTest {
    private static final StrategySpec S1 = Scenario.spec(StrategyIds.S1_EVENT_REBOUND);
    private static final StrategySpec S2 = Scenario.spec(StrategyIds.S2_TREND_PULLBACK);
    private static final StrategySpec S3 = Scenario.spec(StrategyIds.S3_BAND_REVERSION);
    private static final StrategySpec S4 = Scenario.spec(StrategyIds.S4_BREAKOUT_RETEST);
    private static final StrategySpec S5 = Scenario.spec(StrategyIds.S5_ENTRY_COMPARISON);

    private static void assertNumber(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    // ── S1 ──────────────────────────────────────────────────────

    /** B01: the rebound is confirmed only once the bar after the fall has closed. */
    @Test void reboundConfirmsAtTheCloseOfTheFollowingBar() {
        TradePlan plan = StrategyFixtures.plan(StrategyFixtures.reboundThesisAt());
        Scenario scenario = Scenario.on(StrategyFixtures.rebound()).plan(plan);

        StrategyEvaluation afterFall = scenario.evaluate(S1, closeOf(20));
        assertTrue(afterFall.signals().isEmpty());
        Observation watching = Scenario.only(afterFall);
        assertEquals(Observation.State.WATCHING, watching.state());
        assertNumber("100", watching.levels().get("referenceHigh"));
        assertNumber("96.8", watching.levels().get("low"));

        // One minute before the close the following bar is still running.
        assertTrue(scenario.evaluate(S1, Scenario.minutesAfter(closeOf(21), -1)).signals().isEmpty());

        StrategyEvaluation confirmed = scenario.evaluate(S1, closeOf(21));
        assertTrue(confirmed.complete());
        StrategySignal signal = confirmed.signals().get(0);
        assertEquals(StrategySignal.Type.ENTRY, signal.type());
        assertEquals(OrderIntent.ENTRY, signal.intent());
        assertEquals(closeOf(21), signal.confirmedAt());
        assertNumber("99", signal.referencePrice());
        assertEquals(watching.id(), signal.observation());
        assertFalse(signal.explanation().isEmpty());
    }

    @Test void reboundWithoutRecoveryStaysAnObservation() {
        StrategyEvaluation evaluation = Scenario.on(StrategyFixtures.reboundWithoutRecovery())
                .plan(StrategyFixtures.plan(StrategyFixtures.reboundThesisAt())).evaluate(S1);
        assertTrue(evaluation.complete());
        assertTrue(evaluation.signals().isEmpty());
        assertEquals(Observation.State.WATCHING, Scenario.only(evaluation).state());
    }

    /** B01: a thesis refuted before the confirming close gives no entry. */
    @Test void refutedThesisGivesNoEntry() {
        TradePlan plan = StrategyFixtures.withState(StrategyFixtures.plan(StrategyFixtures.reboundThesisAt()), ThesisState.REFUTED,
                Scenario.minutesAfter(closeOf(20), 1), "Prognose gesenkt");
        StrategyEvaluation evaluation = Scenario.on(StrategyFixtures.rebound()).plan(plan).evaluate(S1);
        assertTrue(evaluation.signals().isEmpty());
        assertEquals(Observation.State.DISCARDED, Scenario.only(evaluation).state());
        assertTrue(Scenario.has(evaluation, Finding.Codes.THESIS_REFUTED));
    }

    @Test void refutationAfterTheConfirmingCloseWithholdsTheSignal() {
        TradePlan plan = StrategyFixtures.withState(StrategyFixtures.plan(StrategyFixtures.reboundThesisAt()), ThesisState.REFUTED,
                Scenario.minutesAfter(closeOf(21), 1), "Prognose gesenkt");
        StrategyEvaluation evaluation = Scenario.on(StrategyFixtures.rebound()).plan(plan).evaluate(S1, Scenario.minutesAfter(closeOf(21), 2));
        assertTrue(evaluation.signals().isEmpty());
        assertTrue(Scenario.has(evaluation, Finding.Codes.THESIS_REFUTED));
    }

    @Test void passedDeadlineGivesNoEntry() {
        TradePlan plan = StrategyFixtures.withState(StrategyFixtures.plan(StrategyFixtures.reboundThesisAt()), ThesisState.EXPIRED,
                Scenario.minutesAfter(closeOf(20), 1), "Frist abgelaufen");
        StrategyEvaluation evaluation = Scenario.on(StrategyFixtures.rebound()).plan(plan).evaluate(S1);
        assertTrue(evaluation.signals().isEmpty());
        assertEquals(Observation.State.EXPIRED, Scenario.only(evaluation).state());
        assertTrue(Scenario.has(evaluation, Finding.Codes.DEADLINE_PASSED));
    }

    @Test void reboundReportsMissingHistoryAndMissingThesis() {
        StrategyEvaluation shortHistory = Scenario.on(StrategyFixtures.rebound()).plan(StrategyFixtures.plan(closeOf(9))).evaluate(S1);
        assertFalse(shortHistory.complete());
        assertTrue(Scenario.has(shortHistory, Finding.Codes.HISTORY_TOO_SHORT));
        assertTrue(shortHistory.signals().isEmpty());

        StrategyEvaluation noPlan = Scenario.on(StrategyFixtures.rebound()).evaluate(S1);
        assertFalse(noPlan.complete());
        assertTrue(Scenario.has(noPlan, StrategyCodes.THESIS_REQUIRED));
    }

    @Test void unfinishedBarAndStaleDataConfirmNothing() {
        TradePlan plan = StrategyFixtures.plan(StrategyFixtures.reboundThesisAt());
        StrategyEvaluation running = Scenario.on(StrategyFixtures.rebound()).plan(plan).lastBarUnfinished().evaluate(S1);
        assertTrue(running.signals().isEmpty());
        assertTrue(Scenario.has(running, Finding.Codes.BAR_NOT_CLOSED));
        assertEquals(Observation.State.WATCHING, Scenario.only(running).state());

        StrategyEvaluation stale = Scenario.on(StrategyFixtures.rebound()).plan(plan).quality(DataQuality.STALE).evaluate(S1);
        assertFalse(stale.complete());
        assertTrue(stale.signals().isEmpty());
        assertTrue(Scenario.has(stale, Finding.Codes.DATA_STALE));
    }

    @Test void confirmedObservationYieldsNoSecondSignal() {
        TradePlan plan = StrategyFixtures.plan(StrategyFixtures.reboundThesisAt());
        Scenario scenario = Scenario.on(StrategyFixtures.rebound()).plan(plan);
        StrategyEvaluation first = scenario.evaluate(S1);
        assertEquals(1, first.signals().size());
        // A tick, a reconnect or a restart evaluates again with what is already known.
        StrategyEvaluation again = scenario.known(first.observations()).evaluate(S1);
        assertTrue(again.signals().isEmpty());
        assertEquals(first.observations(), again.observations());
    }

    @Test void lateFirstEvaluationDoesNotHandOutAnExpiredEntry() {
        String[][] rows = TradingFixtures.concat(StrategyFixtures.rebound(), new String[][] {StrategyFixtures.row("99", "99.5", "98.8", "99.2")});
        StrategyEvaluation late = Scenario.on(rows).plan(StrategyFixtures.plan(StrategyFixtures.reboundThesisAt())).evaluate(S1);
        assertTrue(late.signals().isEmpty());
        assertTrue(Scenario.has(late, StrategyCodes.SIGNAL_EXPIRED));
        assertEquals(Observation.State.CONFIRMED, Scenario.only(late).state());
    }

    @Test void resetStartsANewObservationUnderANewId() {
        TradePlan plan = StrategyFixtures.plan(StrategyFixtures.reboundThesisAt());
        StrategyEvaluation first = Scenario.on(StrategyFixtures.rebound()).plan(plan).evaluate(S1);
        Observation reset = ObservationResets.reset(Scenario.only(first), closeOf(21));
        // After the reset the same pattern repeats: twenty bars at 100, a fall, a recovery.
        String[][] rows = TradingFixtures.concat(StrategyFixtures.rebound(), StrategyFixtures.rebound());
        StrategyEvaluation second = Scenario.on(rows).plan(plan).known(List.of(reset)).evaluate(S1);
        assertEquals(1, second.signals().size());
        assertNotEquals(reset.id(), second.signals().get(0).observation());
        assertTrue(second.signals().get(0).observation().value().endsWith(":1"));
        assertTrue(second.observations().contains(reset));
    }

    // ── S2 ──────────────────────────────────────────────────────

    @Test void pullbackInUptrendConfirmsOnTheRecoveryBar() {
        StrategyEvaluation evaluation = Scenario.on(StrategyFixtures.pullback(true)).daily(StrategyFixtures.dailyTrend(true)).evaluate(S2);
        assertTrue(evaluation.complete());
        assertEquals(1, evaluation.signals().size());
        assertEquals(closeOf(17), evaluation.signals().get(0).confirmedAt());
        Observation observation = Scenario.only(evaluation);
        assertEquals(closeOf(16), observation.startedAt());
        assertEquals(TradingFixtures.calendar().sessionEnd(java.time.LocalDate.of(2026, 3, 2)), observation.endsAt());
    }

    @Test void pullbackNeedsTheUptrendAndTheRecovery() {
        assertTrue(Scenario.on(StrategyFixtures.pullback(true)).daily(StrategyFixtures.dailyTrend(false)).evaluate(S2).observations().isEmpty());

        Scenario noRecovery = Scenario.on(StrategyFixtures.pullback(false)).daily(StrategyFixtures.dailyTrend(true));
        StrategyEvaluation watching = noRecovery.evaluate(S2);
        assertTrue(watching.signals().isEmpty());
        assertEquals(Observation.State.WATCHING, Scenario.only(watching).state());
        // At the end of the session the observation lapses.
        StrategyEvaluation evening = noRecovery.evaluate(S2, Instant.parse("2026-03-02T16:30:00Z"));
        assertEquals(Observation.State.EXPIRED, Scenario.only(evening).state());
    }

    /** B02: the running daily bar is never read, whatever its close turns out to be. */
    @Test void pullbackNeverReadsTheUnfinishedDailyBar() {
        Scenario high = Scenario.on(StrategyFixtures.pullback(true)).daily(StrategyFixtures.dailyTrend(true, "1000"));
        Scenario low = Scenario.on(StrategyFixtures.pullback(true)).daily(StrategyFixtures.dailyTrend(true, "1"));
        StrategyEvaluation withHigh = high.evaluate(S2);
        StrategyEvaluation withLow = low.evaluate(S2);
        assertEquals(withHigh.observations(), withLow.observations());
        assertEquals(withHigh.signals(), withLow.signals());
        assertEquals(1, withHigh.signals().size());
        assertTrue(Scenario.has(withHigh, Finding.Codes.BAR_NOT_CLOSED));

        // A falling trend stays a falling trend even when today's running bar trades far above it.
        assertTrue(Scenario.on(StrategyFixtures.pullback(true)).daily(StrategyFixtures.dailyTrend(false, "1000")).evaluate(S2).observations().isEmpty());
    }

    @Test void pullbackReportsMissingDailyHistory() {
        BarSeries full = StrategyFixtures.dailyTrend(true);
        BarSeries twenty = new BarSeries(full.listing(), full.period(), full.zone(), full.bars().subList(40, 60), full.source(),
                full.quality(), full.loadedAt(), false);
        StrategyEvaluation shortDaily = Scenario.on(StrategyFixtures.pullback(true)).daily(twenty).evaluate(S2);
        assertFalse(shortDaily.complete());
        assertTrue(Scenario.has(shortDaily, Finding.Codes.HISTORY_TOO_SHORT));

        StrategyEvaluation noDaily = Scenario.on(StrategyFixtures.pullback(true)).evaluate(S2);
        assertFalse(noDaily.complete());
        assertTrue(Scenario.has(noDaily, Finding.Codes.DATA_MISSING));

        String[][] fewBars = Arrays.copyOfRange(StrategyFixtures.pullback(true), 0, 10);
        assertTrue(Scenario.has(Scenario.on(fewBars).daily(full).evaluate(S2), Finding.Codes.HISTORY_TOO_SHORT));
    }

    @Test void multiDayPullbackIsItsOwnVariant() {
        StrategySpec daily = Scenario.spec(StrategyIds.S2_TREND_PULLBACK, AggregationPeriod.ONE_DAY);
        BarSeries trend = StrategyFixtures.dailyTrend(true);
        List<Candle> candles = new ArrayList<>(trend.closedCandles());
        Instant next = candles.get(candles.size() - 1).time().plus(Duration.ofDays(1));
        candles.add(new Candle(next, TradingFixtures.n("129.4"), TradingFixtures.n("129.5"), TradingFixtures.n("128.2"), TradingFixtures.n("128.4"), 1000L));
        BarSeries fallen = TradingFixtures.series(trend.listing(), AggregationPeriod.ONE_DAY, candles);
        StrategyEvaluation watching = Scenario.on(fallen).evaluate(daily);
        assertTrue(watching.signals().isEmpty());
        assertEquals(Observation.State.WATCHING, Scenario.only(watching).state());

        candles.add(new Candle(next.plus(Duration.ofDays(1)), TradingFixtures.n("128.5"), TradingFixtures.n("129.9"), TradingFixtures.n("128.4"),
                TradingFixtures.n("129.7"), 1000L));
        StrategyEvaluation confirmed = Scenario.on(TradingFixtures.series(trend.listing(), AggregationPeriod.ONE_DAY, candles)).evaluate(daily);
        assertEquals(1, confirmed.signals().size());
        assertNotEquals(daily.parameterVersion(), S2.parameterVersion());

        StrategyEvaluation tooShort = Scenario.on(TradingFixtures.series(trend.listing(), AggregationPeriod.ONE_DAY, candles.subList(0, 30))).evaluate(daily);
        assertTrue(Scenario.has(tooShort, Finding.Codes.HISTORY_TOO_SHORT));
    }

    // ── S3 ──────────────────────────────────────────────────────

    @Test void bandReversionConfirmsOnTheFirstCloseBackInside() {
        Scenario scenario = Scenario.on(StrategyFixtures.bandReversion());
        StrategyEvaluation below = scenario.evaluate(S3, closeOf(20));
        assertTrue(below.signals().isEmpty());
        assertEquals(Observation.State.WATCHING, Scenario.only(below).state());

        StrategyEvaluation back = scenario.evaluate(S3);
        StrategySignal signal = back.signals().get(0);
        assertEquals(closeOf(21), signal.confirmedAt());
        // The target is the middle band at the signal: the mean of the last twenty closes.
        assertNumber("99.795", signal.target());
        assertEquals(signal.target(), Scenario.only(back).levels().get("middleBand"));
        assertTrue(Scenario.only(back).levels().containsKey("rsi"));
    }

    @Test void bandReversionNeedsACloseBelowTheBand() {
        StrategyEvaluation evaluation = Scenario.on(StrategyFixtures.swinging(24)).evaluate(S3);
        assertTrue(evaluation.complete());
        assertTrue(evaluation.observations().isEmpty());
    }

    /** B02: too little warm-up is reported, not answered with "no signal". */
    @Test void bandReversionReportsMissingWarmUp() {
        StrategyEvaluation evaluation = Scenario.on(StrategyFixtures.swinging(10)).evaluate(S3);
        assertFalse(evaluation.complete());
        assertTrue(Scenario.has(evaluation, Finding.Codes.HISTORY_TOO_SHORT));
        assertTrue(evaluation.signals().isEmpty());
    }

    @Test void rsiFilterIsOptionalAndMeasuredSeparately() {
        Scenario scenario = Scenario.on(StrategyFixtures.bandReversion());
        StrategySpec strict = Scenario.with(S3, "useRsi", "1");
        assertTrue(scenario.evaluate(strict).observations().isEmpty());
        StrategySpec loose = Scenario.with(strict, "rsiMax", "60");
        assertEquals(1, scenario.evaluate(loose).signals().size());
        assertNotEquals(S3.parameterVersion(), strict.parameterVersion());
        assertNotEquals(strict.parameterVersion(), loose.parameterVersion());
    }

    // ── S4 and S5 ───────────────────────────────────────────────

    /** B03: only the path with a confirmed retest gives a signal. */
    @Test void breakoutNeedsTheRetest() {
        StrategyEvaluation with = Scenario.on(StrategyFixtures.breakout(true)).evaluate(S4);
        assertEquals(1, with.signals().size());
        assertEquals(closeOf(22), with.signals().get(0).confirmedAt());
        assertNumber("100", Scenario.only(with).levels().get("resistance"));
        assertEquals(closeOf(21), Scenario.only(with).startedAt());

        Scenario without = Scenario.on(StrategyFixtures.breakout(false));
        assertEquals(Observation.State.WATCHING, Scenario.only(without.evaluate(S4, closeOf(24))).state());
        StrategyEvaluation expired = without.evaluate(S4);
        assertTrue(expired.complete());
        assertTrue(expired.signals().isEmpty());
        assertEquals(Observation.State.EXPIRED, Scenario.only(expired).state());
    }

    @Test void breakoutReportsMissingHistory() {
        StrategyEvaluation evaluation = Scenario.on(Arrays.copyOfRange(StrategyFixtures.breakout(true), 0, 10)).evaluate(S4);
        assertFalse(evaluation.complete());
        assertTrue(Scenario.has(evaluation, Finding.Codes.HISTORY_TOO_SHORT));
    }

    /** B03: the comparison shows the entry that never came on the path without a retest. */
    @Test void comparisonCountsTheMissedEntry() {
        TradePlan plan = StrategyFixtures.plan(StrategyFixtures.breakoutThesisAt());
        StrategyEvaluation without = Scenario.on(StrategyFixtures.breakout(false)).plan(plan).evaluate(S5);
        assertEquals(3, without.observations().size());
        assertEquals(1, without.signals().size(), "only the immediate entry exists");
        assertEquals(StrategyFixtures.breakoutThesisAt(), without.signals().get(0).confirmedAt());
        assertNumber("98.9", without.signals().get(0).referencePrice());
        assertEquals(2, without.findings().stream().filter(finding -> finding.code().equals(StrategyCodes.ENTRY_MISSED)).count());
        Observation retest = without.observations().get(2);
        assertEquals(Observation.State.WATCHING, retest.state());
        // From the last close before the thesis (98.9) to the later high of 103.5.
        assertNumber("4.651163", retest.levels().get("missedMovePercent"));

        StrategyEvaluation with = Scenario.on(StrategyFixtures.breakout(true)).plan(plan).evaluate(S5);
        assertEquals(2, with.signals().size(), "immediate entry and entry after the retest");
        assertEquals(closeOf(22), with.signals().get(1).confirmedAt());
        assertEquals(3, with.observations().stream().map(Observation::id).distinct().count());

        assertTrue(Scenario.has(Scenario.on(StrategyFixtures.breakout(true)).evaluate(S5), StrategyCodes.THESIS_REQUIRED));
    }
}
