package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures.closeOf;
import static com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures.row;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** E1 to E6: each rule with a firing, a quiet and an incomplete case; B04. */
class ExitRulesTest {
    private static final Instant ENTRY = StrategyFixtures.START;
    private static final AggregationPeriod DAY = AggregationPeriod.ONE_DAY;
    /** Entry on Monday 2026-03-02 at 09:30 in the demo zone, on daily bars. */
    private static final Instant MONDAY_ENTRY = Instant.parse("2026-03-02T08:30:00Z");

    private static StrategySpec spec(String id) {
        return Scenario.spec(id);
    }

    private static String[][] closes(String... closes) {
        String[][] rows = new String[closes.length][];
        for (int i = 0; i < closes.length; i++) {
            BigDecimal close = new BigDecimal(closes[i]);
            rows[i] = row(closes[i], close.add(new BigDecimal("0.02")).toPlainString(), close.subtract(new BigDecimal("0.02")).toPlainString(), closes[i]);
        }
        return rows;
    }

    private static void assertNumber(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private static StrategySignal onlySignal(StrategyEvaluation evaluation) {
        assertEquals(1, evaluation.signals().size(), () -> "signals: " + evaluation.signals() + " findings: " + evaluation.findings());
        return evaluation.signals().get(0);
    }

    // ── E1 ──────────────────────────────────────────────────────

    @Test void partialProfitFiresAtTheFirstTarget() {
        Scenario scenario = Scenario.on(closes("2.00", "2.05", "2.11", "2.20")).position(ENTRY, "2.00", "1000");
        assertTrue(scenario.evaluate(spec(StrategyIds.E1_PARTIAL_PROFIT), closeOf(1)).signals().isEmpty());
        StrategySignal signal = onlySignal(scenario.evaluate(spec(StrategyIds.E1_PARTIAL_PROFIT)));
        assertEquals(OrderIntent.PARTIAL_PROFIT, signal.intent());
        assertEquals(closeOf(2), signal.confirmedAt());
    }

    @Test void partialProfitStaysQuietBelowTheTargetAndNeedsAPosition() {
        StrategyEvaluation quiet = Scenario.on(closes("2.00", "2.05", "2.09")).position(ENTRY, "2.00", "1000").evaluate(spec(StrategyIds.E1_PARTIAL_PROFIT));
        assertTrue(quiet.complete());
        assertTrue(quiet.signals().isEmpty());
        assertEquals(Observation.State.WATCHING, Scenario.only(quiet).state());

        StrategyEvaluation noPosition = Scenario.on(closes("2.00", "2.11")).evaluate(spec(StrategyIds.E1_PARTIAL_PROFIT));
        assertFalse(noPosition.complete());
        assertTrue(Scenario.has(noPosition, StrategyCodes.POSITION_REQUIRED));
    }

    // ── E4 ──────────────────────────────────────────────────────

    @Test void moneyStopCountsTheWholePositionAfterCosts() {
        // 1,000 pieces at 2.02 are a stake of 2,020; a loss of 100 is reached at 1.92.
        Scenario scenario = Scenario.on(closes("2.00", "1.95", "1.93", "1.91")).position(ENTRY, "2.02", "1000");
        StrategySpec stop = spec(StrategyIds.E4_MONEY_STOP);
        assertTrue(scenario.evaluate(stop, closeOf(2)).signals().isEmpty());
        StrategyEvaluation fired = scenario.evaluate(stop);
        assertEquals(OrderIntent.RISK_EXIT, onlySignal(fired).intent());
        assertNumber("110", Scenario.only(fired).levels().get("loss"));
        assertNumber("1.92", Scenario.only(fired).levels().get("stopPrice"));
        // With 10 of selling costs the limit is reached one bar earlier, at 1.93.
        assertEquals(closeOf(2), onlySignal(scenario.evaluate(Scenario.with(stop, "exitCosts", "10"))).confirmedAt());

        StrategyEvaluation noQuantity = Scenario.on(closes("2.00", "1.80")).position(ENTRY, "2.02", null).evaluate(stop);
        assertFalse(noQuantity.complete());
        assertTrue(Scenario.has(noQuantity, Finding.Codes.DATA_MISSING));
    }

    @Test void percentStopFiresAtTheLossAndNotBefore() {
        StrategySpec stop = spec(StrategyIds.E4_PERCENT_STOP);
        assertTrue(Scenario.on(closes("2.00", "1.70", "1.51")).position(ENTRY, "2.00", "100").evaluate(stop).signals().isEmpty());
        assertEquals(closeOf(2), onlySignal(Scenario.on(closes("2.00", "1.70", "1.50")).position(ENTRY, "2.00", "100").evaluate(stop)).confirmedAt());
        assertTrue(Scenario.has(Scenario.on(closes("2.00", "1.40")).evaluate(stop), StrategyCodes.POSITION_REQUIRED));
    }

    @Test void swingLowStopNeedsAConfirmedLow() {
        StrategySpec stop = spec(StrategyIds.E4_SWING_LOW);
        // A low of 9.50 at the third bar, confirmed two bars later; the close of 9.40 falls below it.
        String[][] rows = {row("10", "10.2", "9.9", "10"), row("10", "10.1", "9.7", "9.8"), row("9.8", "9.9", "9.5", "9.7"),
                row("9.7", "10", "9.6", "9.9"), row("9.9", "10.3", "9.8", "10.2"), row("10.2", "10.3", "9.9", "10"),
                row("10", "10.1", "9.3", "9.4")};
        Scenario scenario = Scenario.on(rows).position(ENTRY, "10", "100");
        assertTrue(scenario.evaluate(stop, closeOf(5)).signals().isEmpty());
        StrategyEvaluation fired = scenario.evaluate(stop);
        assertEquals(closeOf(6), onlySignal(fired).confirmedAt());
        assertNumber("9.5", Scenario.only(fired).levels().get("swingLow"));

        StrategyEvaluation tooShort = Scenario.on(Arrays.copyOfRange(rows, 0, 3)).position(ENTRY, "10", "100").evaluate(stop);
        assertTrue(Scenario.has(tooShort, Finding.Codes.HISTORY_TOO_SHORT));
    }

    @Test void atrTrailOnlyRisesAndFiresBelowIt() {
        StrategySpec trail = Scenario.with(spec(StrategyIds.E4_ATR_TRAIL), "atrMultiple", "2");
        String[][] warmUp = new String[15][];
        Arrays.fill(warmUp, row("100", "100.5", "99.5", "100"));
        String[][] rise = {row("100", "101.5", "99.9", "101"), row("101", "102.5", "100.9", "102"), row("102", "103.5", "101.9", "103")};
        // After the rise a small dip stays above the level; the level does not follow it down.
        String[][] dip = {row("103", "103.1", "102.1", "102.2")};
        Scenario held = Scenario.on(TradingFixtures.concat(warmUp, rise, dip)).position(closeOf(14), "100", "10");
        StrategyEvaluation holding = held.evaluate(trail);
        assertTrue(holding.signals().isEmpty());
        BigDecimal level = Scenario.only(holding).levels().get("trailLevel");
        BigDecimal before = Scenario.only(held.evaluate(trail, closeOf(17))).levels().get("trailLevel");
        assertTrue(level.compareTo(before) >= 0, "the level never falls");

        String[][] fall = {row("102.2", "102.3", "99.8", "100")};
        Scenario stopped = Scenario.on(TradingFixtures.concat(warmUp, rise, dip, fall)).position(closeOf(14), "100", "10");
        assertEquals(OrderIntent.RISK_EXIT, onlySignal(stopped.evaluate(trail)).intent());

        assertTrue(Scenario.has(Scenario.on(rise).position(ENTRY, "100", "10").evaluate(trail), Finding.Codes.HISTORY_TOO_SHORT));
    }

    @Test void timeReviewAndMandatoryTimeExitAreSeparateVariants() {
        // Monday to Thursday without the required move of one percent.
        Scenario flat = Scenario.daily(closes("2.00", "2.00", "2.01", "2.00")).position(MONDAY_ENTRY, "2.00", "1000");
        StrategySpec review = Scenario.spec(StrategyIds.E4_TIME_REVIEW, DAY);
        StrategySpec exit = Scenario.spec(StrategyIds.E4_TIME_EXIT, DAY);

        // Two trading days after Monday is Wednesday; its bar closes at the start of Thursday.
        Instant wednesdayClose = Instant.parse("2026-03-05T00:00:00Z");
        assertTrue(flat.evaluate(review, Instant.parse("2026-03-04T00:00:00Z")).signals().isEmpty());
        StrategySignal warned = onlySignal(flat.evaluate(review, wednesdayClose));
        assertEquals(StrategySignal.Type.WARNING, warned.type());
        assertEquals(OrderIntent.TIME_EXIT, warned.intent());

        assertTrue(flat.evaluate(exit, wednesdayClose).signals().isEmpty(), "the mandatory exit waits for the third day");
        StrategySignal forced = onlySignal(flat.evaluate(exit));
        assertEquals(StrategySignal.Type.EXIT, forced.type());

        // With the move reached on Tuesday neither fires.
        Scenario moved = Scenario.daily(closes("2.00", "2.03", "2.00", "2.00")).position(MONDAY_ENTRY, "2.00", "1000");
        StrategyEvaluation done = moved.evaluate(review);
        assertTrue(done.signals().isEmpty());
        assertEquals(Observation.State.DISCARDED, Scenario.only(done).state());

        assertTrue(Scenario.has(Scenario.daily(closes("2.00", "2.00")).evaluate(review), StrategyCodes.POSITION_REQUIRED));
    }

    // ── E2 and E3 ───────────────────────────────────────────────

    /** B04: the warning comes with the confirmation of the second high, the exit only with the later break. */
    @Test void doubleTopWarnsAtConfirmationAndExitsAtTheNecklineBreak() {
        Scenario scenario = Scenario.on(StrategyFixtures.doubleTop()).position(ENTRY, "97", "100");
        StrategySpec e2 = spec(StrategyIds.E2_FAILED_BREAKOUT);
        StrategySpec e3 = spec(StrategyIds.E3_NECKLINE_BREAK);
        int confirmed = StrategyFixtures.DOUBLE_TOP_CONFIRMED;
        int broken = StrategyFixtures.NECKLINE_BROKEN;

        for (int bar = 0; bar < confirmed; bar++) {
            assertTrue(scenario.evaluate(e2, closeOf(bar)).signals().isEmpty(), "no warning before the confirmation, bar " + bar);
            assertTrue(scenario.evaluate(e3, closeOf(bar)).signals().isEmpty());
        }
        StrategyEvaluation warned = scenario.evaluate(e2, closeOf(confirmed));
        StrategySignal warning = onlySignal(warned);
        assertEquals(StrategySignal.Type.WARNING, warning.type());
        assertEquals(OrderIntent.PATTERN_EXIT, warning.intent());
        assertEquals(closeOf(confirmed), warning.confirmedAt());
        assertNumber("100", Scenario.only(warned).levels().get("firstHigh"));
        assertNumber("100.2", Scenario.only(warned).levels().get("secondHigh"));
        assertNumber("98", Scenario.only(warned).levels().get("neckline"));

        for (int bar = confirmed; bar < broken; bar++) {
            StrategyEvaluation waiting = scenario.evaluate(e3, closeOf(bar));
            assertTrue(waiting.signals().isEmpty(), "no exit before the break, bar " + bar);
            assertEquals(Observation.State.WATCHING, Scenario.only(waiting).state());
        }
        StrategySignal exit = onlySignal(scenario.evaluate(e3, closeOf(broken)));
        assertEquals(StrategySignal.Type.EXIT, exit.type());
        assertEquals(closeOf(broken), exit.confirmedAt(), "never backdated to the high");
        assertNumber("97.9", exit.referencePrice());
    }

    @Test void confirmedBreakoutIsNoDoubleTop() {
        Scenario scenario = Scenario.on(StrategyFixtures.doubleTopBrokenOut()).position(ENTRY, "97", "100");
        assertTrue(scenario.evaluate(spec(StrategyIds.E2_FAILED_BREAKOUT)).observations().isEmpty());
        assertTrue(scenario.evaluate(spec(StrategyIds.E3_NECKLINE_BREAK)).observations().isEmpty());
    }

    @Test void doubleTopReportsMissingHistory() {
        StrategyEvaluation evaluation = Scenario.on(Arrays.copyOfRange(StrategyFixtures.doubleTop(), 0, 10)).evaluate(spec(StrategyIds.E2_FAILED_BREAKOUT));
        assertFalse(evaluation.complete());
        assertTrue(Scenario.has(evaluation, Finding.Codes.HISTORY_TOO_SHORT));
    }

    // ── E5 ──────────────────────────────────────────────────────

    @Test void thesisEventsAreSeparateSignals() {
        StrategySpec e5 = Scenario.spec(StrategyIds.E5_THESIS_AND_DEADLINE, DAY);
        TradePlan plan = StrategyFixtures.plan(MONDAY_ENTRY);
        Scenario scenario = Scenario.daily(closes("2.00", "2.00")).plan(plan).position(MONDAY_ENTRY, "2.00", "1000");

        // In time and unrefuted: nothing fires, the dates are on watch.
        StrategyEvaluation calm = scenario.evaluate(e5, Instant.parse("2026-03-04T10:00:00Z"));
        assertTrue(calm.complete());
        assertTrue(calm.signals().isEmpty());
        assertTrue(calm.observations().stream().allMatch(observation -> observation.state() == Observation.State.WATCHING));

        // Manual refutation.
        Instant refutedAt = Instant.parse("2026-03-04T09:00:00Z");
        TradePlan refuted = StrategyFixtures.withState(plan, ThesisState.REFUTED, refutedAt, "Prognose gesenkt");
        StrategySignal thesisExit = onlySignal(scenario.plan(refuted).evaluate(e5, Instant.parse("2026-03-04T10:00:00Z")));
        assertEquals(OrderIntent.THESIS_EXIT, thesisExit.intent());
        assertEquals(refutedAt, thesisExit.confirmedAt());

        // The planned holding time of 15 trading days ends on Monday 2026-03-23, the deadline one day later.
        List<StrategySignal> late = scenario.plan(plan).evaluate(e5, Instant.parse("2026-03-24T10:00:00Z")).signals();
        assertEquals(List.of(OrderIntent.THESIS_EXIT, OrderIntent.TIME_EXIT), late.stream().map(StrategySignal::intent).toList());
        assertEquals(2, late.stream().map(StrategySignal::observation).distinct().count());

        assertTrue(Scenario.has(Scenario.daily(closes("2.00")).evaluate(e5), StrategyCodes.THESIS_REQUIRED));
    }

    @Test void valuationDayIsAnnouncedAheadAndIntradayCloseIsOptional() {
        StrategySpec e5 = Scenario.spec(StrategyIds.E5_THESIS_AND_DEADLINE, DAY);
        PlanVersion first = StrategyFixtures.plan(MONDAY_ENTRY).current();
        // Deadline and holding time out of the way; the product is valued on 2026-06-19.
        TradePlan plan = new TradePlan(StrategyFixtures.PLAN, Optional.empty(), TradingFixtures.UNDERLYING, com.aresstack.aitrader.domain.trading.TradingMode.DEMO,
                TradePlan.OpenedFrom.FINDER, List.of(new PlanVersion(1, MONDAY_ENTRY, "", new com.aresstack.aitrader.domain.trading.plan.Thesis(
                "Demo", null, MONDAY_ENTRY, "", "", "", "", List.of(), com.aresstack.aitrader.domain.trading.plan.Direction.LONG, null, null, null, "", 0, null),
                ThesisState.ACTIVE, "", Optional.of(TradingFixtures.PRODUCT), Optional.of(TradingFixtures.discountCall()), Optional.empty(),
                Optional.empty(), List.of(), null, TradingContracts.VERSION)));
        assertEquals(1, first.number());
        Scenario scenario = Scenario.daily(closes("2.00", "2.00")).plan(plan).position(MONDAY_ENTRY, "2.00", "1000");
        assertTrue(scenario.evaluate(e5, Instant.parse("2026-06-10T10:00:00Z")).signals().isEmpty());
        StrategySignal notice = onlySignal(scenario.evaluate(e5, Instant.parse("2026-06-16T10:00:00Z")));
        assertEquals(StrategySignal.Type.WARNING, notice.type());
        assertEquals(OrderIntent.PRODUCT_TERMINATION, notice.intent());

        StrategySpec intraday = Scenario.with(e5, "intradayClose", "1");
        assertTrue(scenario.evaluate(intraday, Instant.parse("2026-03-02T15:00:00Z")).signals().isEmpty());
        // The demo session ends at 17:30; fifteen minutes before is 16:15 UTC.
        StrategySignal close = onlySignal(scenario.evaluate(intraday, Instant.parse("2026-03-02T16:20:00Z")));
        assertEquals(Instant.parse("2026-03-02T16:15:00Z"), close.confirmedAt());
        assertEquals(OrderIntent.TIME_EXIT, close.intent());
    }

    // ── E6 ──────────────────────────────────────────────────────

    @Test void priorityOrdersTheExitsOfThePlanAndFlagsTheSameBar() {
        StrategySpec e6 = Scenario.spec(StrategyIds.E6_PRIORITY, DAY);
        StrategySpec partial = Scenario.with(Scenario.spec(StrategyIds.E1_PARTIAL_PROFIT, DAY), "targetPercent", "0.5");
        StrategySpec timeExit = Scenario.with(Scenario.with(Scenario.spec(StrategyIds.E4_TIME_EXIT, DAY), "days", "2"), "minMovePercent", "5");
        StrategySpec percent = Scenario.spec(StrategyIds.E4_PERCENT_STOP, DAY);
        TradePlan plan = StrategyFixtures.plan(MONDAY_ENTRY, TradingFixtures.thesis(), null, List.of(partial, timeExit, percent));

        // Wednesday closes one percent up: the partial profit and the time exit fall into the same bar.
        Scenario scenario = Scenario.daily(closes("2.00", "2.00", "2.02")).plan(plan).position(MONDAY_ENTRY, "2.00", "1000");
        StrategyEvaluation evaluation = scenario.evaluate(e6);
        assertEquals(List.of(OrderIntent.TIME_EXIT, OrderIntent.PARTIAL_PROFIT), evaluation.signals().stream().map(StrategySignal::intent).toList());
        assertTrue(Scenario.has(evaluation, Finding.Codes.INTRABAR_AMBIGUOUS));

        // A crash on Tuesday: the risk exit comes first, whatever else fires later.
        Scenario crash = Scenario.daily(closes("2.00", "1.40", "1.40")).plan(plan).position(MONDAY_ENTRY, "2.00", "1000");
        assertEquals(OrderIntent.RISK_EXIT, crash.evaluate(e6).signals().get(0).intent());
        assertFalse(Scenario.has(crash.evaluate(e6), Finding.Codes.INTRABAR_AMBIGUOUS));

        // Nothing fires on a quiet day, and without a plan the run is incomplete.
        assertTrue(Scenario.daily(closes("2.00")).plan(plan).position(MONDAY_ENTRY, "2.00", "1000").evaluate(e6).signals().isEmpty());
        assertTrue(Scenario.has(Scenario.daily(closes("2.00")).evaluate(e6), StrategyCodes.THESIS_REQUIRED));
    }
}
