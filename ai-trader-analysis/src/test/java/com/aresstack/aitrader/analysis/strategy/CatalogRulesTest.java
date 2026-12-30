package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures.closeOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The chart strategies of the catalogue on synthetic price paths. Every strategy has a
 * path on which its buy signal must appear at a known bar, must not be visible one bar earlier, and must be reported as incomplete on too few bars.
 * The mirrored path gives the counter signal: a reason to sell what was bought, never a bet on falling prices.
 */
class CatalogRulesTest {
    /** One strategy with a path and the bar that confirms its first buy signal. */
    record Case(String id, String[][] rows, int bar) {
        @Override public String toString() {
            return id;
        }
    }

    // ── Paths ───────────────────────────────────────────────────

    private static String s(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String[] bar(double open, double high, double low, double close) {
        return StrategyFixtures.row(s(open), s(high), s(low), s(close));
    }

    /** Bars from closes: each opens halfway between the previous close and its own and has wicks of 0.2. */
    private static String[][] fromCloses(double... closes) {
        String[][] rows = new String[closes.length][];
        for (int i = 0; i < closes.length; i++) {
            double open = i == 0 ? closes[0] : (closes[i - 1] + closes[i]) / 2;
            rows[i] = bar(open, Math.max(open, closes[i]) + 0.2, Math.min(open, closes[i]) - 0.2, closes[i]);
        }
        return rows;
    }

    private static final int TURN = 30;

    /** Thirty bars down by one point each to 100 at bar 30, then thirty bars up by one point each. */
    private static String[][] valley() {
        return valley(TURN);
    }

    /** Down by one point a bar to 100 at bar {@code turn}, then up by one point a bar for as long. */
    private static String[][] valley(int turn) {
        double[] closes = new double[2 * turn + 1];
        for (int i = 0; i <= 2 * turn; i++) closes[i] = 100 + Math.abs(i - turn);
        return fromCloses(closes);
    }

    private static final int JUMP = 30;

    /** Thirty quiet bars around 100, a jump to 104 at bar 30, then quiet again. */
    private static String[][] jump() {
        double[] closes = new double[40];
        for (int i = 0; i < 40; i++) closes[i] = (i < JUMP ? 100 : 104) + (i % 2 == 0 ? 0.1 : -0.1);
        return fromCloses(closes);
    }

    /** A quiet stretch, a slide below the lower band at bar 25 and the close back inside at bar 26. */
    private static String[][] dipAndBack() {
        double[] closes = new double[30];
        for (int i = 0; i < 30; i++) closes[i] = 100 + (i % 2 == 0 ? 0.2 : -0.2);
        closes[25] = 97;
        closes[26] = 99.6;
        return fromCloses(closes);
    }

    /** A high of 105 at bar 8, a fall to 101 and the first close above the high at bar 16. */
    private static String[][] highRetaken() {
        return fromCloses(100, 100.5, 101, 101.5, 102, 103, 104, 104.5, 105, 104, 103, 102, 101, 102, 103, 104.5, 106, 107);
    }

    private static String[][] flat(int count) {
        String[][] rows = new String[count][];
        for (int i = 0; i < count; i++) rows[i] = bar(100, 100, 100, 100);
        return rows;
    }

    private static String[][] patternPath(String[] signalBar) {
        List<String[]> rows = new ArrayList<>(List.of(flat(4)));
        rows.add(bar(100, 101, 99, 100));
        rows.add(signalBar);
        rows.add(bar(100, 100, 100, 100));
        return rows.toArray(String[][]::new);
    }

    /** The same path upside down around 100: every buy signal becomes a counter signal at the same bar. */
    private static String[][] mirror(String[][] rows) {
        String[][] mirrored = new String[rows.length][];
        for (int i = 0; i < rows.length; i++) {
            mirrored[i] = StrategyFixtures.row(flip(rows[i][0]), flip(rows[i][2]), flip(rows[i][1]), flip(rows[i][3]));
        }
        return mirrored;
    }

    private static String flip(String price) {
        return new BigDecimal("200").subtract(new BigDecimal(price)).toPlainString();
    }

    /** Closes on straight lines from one turning point to the next: level, number of bars, level, … */
    private static double[] lines(double start, double... legs) {
        List<Double> closes = new ArrayList<>(List.of(start));
        double from = start;
        for (int leg = 0; leg < legs.length; leg += 2) {
            for (int i = 1; i <= legs[leg]; i++) closes.add(from + (legs[leg + 1] - from) * i / legs[leg]);
            from = legs[leg + 1];
        }
        return closes.stream().mapToDouble(Double::doubleValue).toArray();
    }

    private static final int ENGULFED = 26;

    /** A slide by one point a bar to 100 at bar 25; the next bar opens lower and closes above the two before it. */
    private static String[][] engulfingAtTheLow() {
        String[][] rows = Arrays.copyOf(fromCloses(lines(125, 25, 100, 3, 104)), ENGULFED + 3);
        rows[ENGULFED] = bar(99.7, 101.9, 99.5, 101.7);
        return rows;
    }

    /** Two lows at the same level with a high of 96 between them, then the way up through it. */
    private static double[] doubleBottom() {
        return lines(105, 6, 110, 20, 90, 8, 96, 8, 90, 14, 102);
    }

    static Stream<Case> cases() {
        return Stream.of(
                // Opens above the previous close of 100 and closes above its open.
                new Case(CatalogStrategyIds.BAR_UP_DOWN, patternPath(bar(100.5, 101.2, 100.4, 101)), 5),
                new Case(CatalogStrategyIds.BOLLINGER_DIRECTED, dipAndBack(), 26),
                // Bars 31, 32 and 33 are the first three rising closes.
                new Case(CatalogStrategyIds.CONSECUTIVE_UP_DOWN, valley(), TURN + 3),
                new Case(CatalogStrategyIds.INSIDE_BAR, patternPath(bar(100, 100.8, 99.5, 100.6)), 5),
                new Case(CatalogStrategyIds.KELTNER_CHANNELS, jump(), JUMP),
                // The MACD needs its warm-up of 34 bars before the turn, so the valley is deeper here.
                new Case(CatalogStrategyIds.MACD, valley(60), 61),
                // Momentum(12) turns positive when the close exceeds the close twelve bars earlier: seven bars after the low.
                new Case(CatalogStrategyIds.MOMENTUM, valley(), TURN + 7),
                // Close 103 against a nine-bar average of 102.33; one bar earlier it was 102 against 102.67.
                new Case(CatalogStrategyIds.MA_CROSSOVER, valley(), TURN + 3),
                new Case(CatalogStrategyIds.OUTSIDE_BAR, patternPath(bar(99.5, 101.5, 98.5, 101)), 5),
                new Case(CatalogStrategyIds.PARABOLIC_SAR, valley(), TURN + 3),
                // The low of bar 30 is confirmed by two higher lows.
                new Case(CatalogStrategyIds.PIVOT_EXTENSION, valley(), TURN + 2),
                new Case(CatalogStrategyIds.PIVOT_REVERSAL, highRetaken(), 16),
                new Case(CatalogStrategyIds.PRICE_CHANNEL, jump(), JUMP),
                new Case(CatalogStrategyIds.RSI, valley(), TURN + 5),
                new Case(CatalogStrategyIds.STOCHASTIC_SLOW, valley(), TURN + 1),
                new Case(CatalogStrategyIds.SUPERTREND, valley(), TURN + 4),
                // Nine-bar average 106 against a 21-bar average of 105.24.
                new Case(CatalogStrategyIds.TWO_MA_CROSSOVER, valley(), TURN + 10),
                new Case(CatalogStrategyIds.VOLATILITY_EXPANSION, jump(), JUMP),
                new Case(CatalogStrategyIds.CANDLE_PATTERNS, engulfingAtTheLow(), ENGULFED),
                // The second low is at bar 42; from there the closes rise by 0.86 a bar and pass the high of 96.2 with the eighth.
                new Case(CatalogStrategyIds.CHART_PATTERNS, fromCloses(doubleBottom()), 50));
    }

    private static int barOf(StrategySignal signal) {
        for (int i = 0; i < 200; i++) {
            if (closeOf(i).equals(signal.confirmedAt())) return i;
        }
        throw new AssertionError("Signal outside the path: " + signal);
    }

    private static List<StrategySignal> scan(Scenario scenario, StrategySpec spec) {
        return Scenario.ENGINE.scan(spec, scenario.at(scenario.end())).signals();
    }

    private static List<StrategySignal> sells(Scenario scenario, String id) {
        return StrategyScan.sells(Scenario.ENGINE, Scenario.spec(id), scenario.at(scenario.end())).signals();
    }

    // ── Entry: positive, negative, incomplete ───────────────────

    @Test void everyStrategyIsCovered() {
        assertEquals(CatalogStrategyIds.entries(), cases().map(Case::id).toList());
    }

    @ParameterizedTest @MethodSource("cases")
    void longSignalAppearsAtItsBarAndNotOneBarEarlier(Case c) {
        Scenario scenario = Scenario.on(c.rows());
        StrategySpec spec = Scenario.spec(c.id());
        List<StrategySignal> all = scan(scenario, spec);
        assertFalse(all.isEmpty(), "no long signal on the path");
        StrategySignal first = all.get(0);
        int bar = barOf(first);
        assertEquals(c.bar(), bar);
        all.forEach(signal -> assertEquals(Direction.LONG, signal.direction()));
        assertEquals(StrategySignal.Type.ENTRY, first.type());
        assertEquals(OrderIntent.ENTRY, first.intent());
        assertFalse(first.explanation().isEmpty());

        // Live evaluation: nothing while the signal bar is still running, the signal at its close, expired one bar later.
        StrategyEvaluation before = scenario.evaluate(spec, Scenario.minutesAfter(closeOf(bar), -1));
        assertTrue(before.signals().isEmpty(), "visible before the close of bar " + bar);
        StrategyEvaluation at = scenario.evaluate(spec, closeOf(bar));
        assertTrue(at.complete());
        assertEquals(List.of(first), at.signals());
        if (bar + 1 < c.rows().length) {
            StrategyEvaluation later = scenario.evaluate(spec, closeOf(bar + 1));
            assertTrue(later.signals().stream().noneMatch(signal -> signal.observation().equals(first.observation())));
        }
        // Whatever a scan over the history contains, the live evaluation delivered at that close.
        for (StrategySignal signal : all) {
            assertTrue(scenario.evaluate(spec, signal.confirmedAt()).signals().contains(signal), "not delivered live: " + signal.confirmedAt());
        }
        // Later bars never change what was decided: the same history gives the same signal.
        assertEquals(first, scan(Scenario.on(Arrays.copyOf(c.rows(), bar + 1)), spec).get(0));
    }

    @ParameterizedTest @MethodSource("cases")
    void aFlatPathGivesNoSignalAndABuyIsNoReasonToSell(Case c) {
        StrategyEvaluation flat = Scenario.on(flat(60)).evaluate(Scenario.spec(c.id()));
        assertTrue(flat.complete());
        assertTrue(scan(Scenario.on(flat(60)), Scenario.spec(c.id())).isEmpty(), "buy signal on a flat path");
        assertTrue(sells(Scenario.on(flat(60)), c.id()).isEmpty(), "sell signal on a flat path");

        Scenario scenario = Scenario.on(c.rows());
        int bar = barOf(scan(scenario, Scenario.spec(c.id())).get(0));
        assertTrue(sells(scenario, c.id()).stream().noneMatch(signal -> barOf(signal) == bar));
    }

    @ParameterizedTest @MethodSource("cases")
    void tooFewBarsAreReportedAsIncomplete(Case c) {
        StrategyEvaluation evaluation = Scenario.on(flat(1)).evaluate(Scenario.spec(c.id()));
        assertFalse(evaluation.complete());
        assertTrue(Scenario.has(evaluation, Finding.Codes.HISTORY_TOO_SHORT));
        assertTrue(evaluation.signals().isEmpty());
    }

    // ── Counter signal and exit ─────────────────────────────────

    @ParameterizedTest @MethodSource("cases")
    void theMirroredPathGivesTheCounterSignalAtTheSameBarAndItOnlySells(Case c) {
        int bar = barOf(scan(Scenario.on(c.rows()), Scenario.spec(c.id())).get(0));
        Scenario mirrored = Scenario.on(mirror(c.rows()));
        List<StrategySignal> sells = sells(mirrored, c.id());
        assertFalse(sells.isEmpty());
        assertEquals(bar, barOf(sells.get(0)));
        sells.forEach(signal -> {
            assertEquals(StrategySignal.Type.EXIT, signal.type());
            assertEquals(OrderIntent.PATTERN_EXIT, signal.intent());
            // It sells what was bought; nothing in the catalogue bets on falling prices.
            assertEquals(Direction.LONG, signal.direction());
        });
        // A buy never appears at the bar of a counter signal, and a spec stored with the old
        // direction means the same as one without it.
        List<StrategySignal> buys = scan(mirrored, Scenario.spec(c.id()));
        buys.forEach(signal -> assertEquals(StrategySignal.Type.ENTRY, signal.type()));
        for (String stored : List.of("1", "0", "-1")) {
            List<StrategySignal> before = scan(mirrored, Scenario.with(Scenario.spec(c.id()), "direction", stored));
            assertEquals(buys.stream().map(StrategySignal::confirmedAt).toList(), before.stream().map(StrategySignal::confirmedAt).toList());
        }
    }

    @Test void strategiesWithoutACounterSignalGiveNone() {
        Scenario scenario = Scenario.on(valley());
        for (String id : List.of(StrategyIds.S2_TREND_PULLBACK, StrategyIds.S3_BAND_REVERSION, StrategyIds.E4_ATR_TRAIL)) {
            assertTrue(sells(scenario, id).isEmpty(), id);
        }
    }

    @ParameterizedTest @MethodSource("cases")
    void theExitSellsWhatIsHeldOnTheCounterSignal(Case c) {
        int bar = barOf(scan(Scenario.on(c.rows()), Scenario.spec(c.id())).get(0));
        StrategySpec exit = Scenario.spec(CatalogStrategyIds.exitOf(c.id()));
        Instant entry = closeOf(0);
        Scenario held = Scenario.on(mirror(c.rows())).position(entry, "100", "10");

        assertTrue(held.evaluate(exit, closeOf(bar - 1)).signals().isEmpty());
        StrategyEvaluation fired = held.evaluate(exit, closeOf(bar));
        assertEquals(1, fired.signals().size());
        StrategySignal signal = fired.signals().get(0);
        assertEquals(StrategySignal.Type.EXIT, signal.type());
        assertEquals(OrderIntent.PATTERN_EXIT, signal.intent());
        assertEquals(closeOf(bar), signal.confirmedAt());
        // Exits do not expire, and one position gets one signal.
        assertEquals(List.of(signal), held.evaluate(exit).signals());

        // On the unmirrored path the rule gives a buy signal at that bar, which is no reason to sell.
        assertTrue(Scenario.on(c.rows()).position(closeOf(bar - 1), "100", "10").evaluate(exit, closeOf(bar)).signals().isEmpty());
        // Without a position the exit says what is missing.
        StrategyEvaluation without = Scenario.on(c.rows()).evaluate(exit);
        assertFalse(without.complete());
        assertTrue(Scenario.has(without, StrategyCodes.POSITION_REQUIRED));
    }

    // ── Configuration ───────────────────────────────────────────

    @Test void parametersChangeTheSignalAndTheParameterVersion() {
        Scenario scenario = Scenario.on(valley());
        StrategySpec three = Scenario.spec(CatalogStrategyIds.CONSECUTIVE_UP_DOWN);
        StrategySpec five = Scenario.with(three, "upBars", "5");
        assertEquals(TURN + 5, barOf(scan(scenario, five).get(0)));
        assertNotEquals(three.parameterVersion(), five.parameterVersion());

        StrategySpec confirmed = Scenario.with(Scenario.spec(CatalogStrategyIds.MA_CROSSOVER), "confirmBars", "3");
        int plain = barOf(scan(scenario, Scenario.spec(CatalogStrategyIds.MA_CROSSOVER)).get(0));
        assertEquals(plain + 2, barOf(scan(scenario, confirmed).get(0)));
    }

    @Test void aFastPeriodNotBelowTheSlowOneIsRefused() {
        StrategySpec crossed = Scenario.with(Scenario.spec(CatalogStrategyIds.TWO_MA_CROSSOVER), "fast", "30");
        StrategyEvaluation evaluation = Scenario.on(valley()).evaluate(crossed);
        assertFalse(evaluation.complete());
        assertTrue(Scenario.has(evaluation, StrategyCodes.PARAMETER_RANGE));
        assertTrue(Scenario.has(Scenario.on(valley()).evaluate(Scenario.with(Scenario.spec(CatalogStrategyIds.MACD), "fast", "40")), StrategyCodes.PARAMETER_RANGE));
    }

    @Test void withAPlanOneSignalIsEnoughAndAPlanForFallingPricesGetsNone() {
        Scenario scenario = Scenario.on(valley()).plan(StrategyFixtures.plan(closeOf(TURN)));
        StrategySpec spec = Scenario.spec(CatalogStrategyIds.CONSECUTIVE_UP_DOWN);
        List<StrategySignal> signals = scan(scenario, spec);
        assertEquals(1, signals.size());
        assertEquals(TURN + 3, barOf(signals.get(0)));
        // A plan that expects falling prices gets no buy from any strategy.
        StrategyEvaluation contradiction = Scenario.on(valley()).plan(fallingPlan()).evaluate(spec);
        assertTrue(contradiction.signals().isEmpty());
        assertTrue(Scenario.has(contradiction, StrategyCodes.DIRECTION_UNSUPPORTED));
    }

    @Test void entryAndExitOfDifferentStrategiesCombine() {
        // Bought on the RSI signal after the low, sold when the price channel breaks down later.
        double[] closes = new double[100];
        for (int i = 0; i < 100; i++) closes[i] = i <= 30 ? 130 - i : i <= 60 ? 70 + i : 190 - i;
        Scenario path = Scenario.on(fromCloses(closes));
        StrategySignal entry = scan(path, Scenario.spec(CatalogStrategyIds.RSI)).get(0);
        assertTrue(barOf(entry) > 30 && barOf(entry) < 60);
        StrategyEvaluation exit = path.position(entry.confirmedAt(), entry.referencePrice().toPlainString(), "10")
                .evaluate(Scenario.spec(CatalogStrategyIds.exitOf(CatalogStrategyIds.PRICE_CHANNEL)));
        assertEquals(1, exit.signals().size());
        assertTrue(barOf(exit.signals().get(0)) > 60);
    }

    @Test void theShortestAcceptedHistoryAlreadyDeliversItsSignal() {
        // Twenty quiet bars and the breakout on the twenty-first: exactly the history the channel needs.
        double[] closes = new double[21];
        Arrays.fill(closes, 100);
        closes[20] = 103;
        Scenario shortest = Scenario.on(fromCloses(closes));
        StrategySpec channel = Scenario.spec(CatalogStrategyIds.PRICE_CHANNEL);
        StrategyEvaluation live = shortest.evaluate(channel);
        assertTrue(live.complete());
        assertEquals(1, live.signals().size());
        assertEquals(closeOf(20), live.signals().get(0).confirmedAt());
        assertFalse(Scenario.on(fromCloses(Arrays.copyOf(closes, 20))).evaluate(channel).complete());

        // Momentum(12) needs fourteen bars; a rise on the fourteenth is delivered there.
        double[] rising = new double[14];
        Arrays.fill(rising, 100);
        rising[13] = 102;
        StrategyEvaluation momentum = Scenario.on(fromCloses(rising)).evaluate(Scenario.spec(CatalogStrategyIds.MOMENTUM));
        assertTrue(momentum.complete());
        assertEquals(closeOf(13), momentum.signals().get(0).confirmedAt());
    }

    private static com.aresstack.aitrader.domain.trading.plan.TradePlan fallingPlan() {
        com.aresstack.aitrader.domain.trading.plan.Thesis rising = com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.thesis();
        return StrategyFixtures.plan(closeOf(0), new com.aresstack.aitrader.domain.trading.plan.Thesis(rising.event(),
                rising.publishedAt(), rising.noticedAt(), rising.source(), rising.overreaction(), rising.persistingAssumption(),
                rising.invalidation(), rising.counterArguments(), Direction.SHORT, rising.expectedMovePercent(), rising.targetPrice(),
                rising.deadline(), rising.marketRegime(), rising.maxHoldingDays(), rising.origin()), null, List.of());
    }

    @Test void aRevisedThesisDoesNotRewriteAnEarlierDecision() {
        com.aresstack.aitrader.domain.trading.plan.TradePlan falling = fallingPlan();
        StrategySpec spec = Scenario.spec(CatalogStrategyIds.CONSECUTIVE_UP_DOWN);
        // At bar 40 the plan turns to rising prices. The buy signal of bar 33 was not given then,
        // and it is not made up afterwards.
        com.aresstack.aitrader.domain.trading.plan.PlanVersion first = falling.current();
        com.aresstack.aitrader.domain.trading.plan.TradePlan revised = falling.with(new com.aresstack.aitrader.domain.trading.plan.PlanVersion(2,
                closeOf(40), "Richtung gedreht", com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.thesis(), first.state(),
                first.chartDeviation(), first.product(), first.productTerms(),
                first.profile(), first.entry(), first.exits(), first.limits(), first.contractVersion()));
        assertTrue(scan(Scenario.on(valley()).plan(revised), spec).stream().noneMatch(signal -> barOf(signal) < 40));

        // A plan that expected rising prices from the start takes the signal after the low.
        StrategySignal entry = scan(Scenario.on(valley()).plan(StrategyFixtures.plan(closeOf(0))), spec).get(0);
        assertEquals(TURN + 3, barOf(entry));
        assertEquals(Direction.LONG, entry.direction());
    }
}
