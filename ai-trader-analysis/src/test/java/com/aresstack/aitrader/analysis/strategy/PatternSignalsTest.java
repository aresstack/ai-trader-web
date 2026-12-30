package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.pattern.PatternTolerance;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures.closeOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Buying and selling on the patterns of the chart: the same finds as there, what can be chosen, and what a stored run remembers. */
class PatternSignalsTest {
    private static final String CANDLES = CatalogStrategyIds.CANDLE_PATTERNS;
    private static final String FORMATIONS = CatalogStrategyIds.CHART_PATTERNS;

    /** Two years of invented prices with calm and wild stretches. */
    private static final String[][] MARKET = market(3, 520);

    private static String[][] market(int seed, int bars) {
        Random random = new Random(seed);
        String[][] rows = new String[bars][];
        double close = 100;
        for (int i = 0; i < bars; i++) {
            double wild = 0.008 + 0.006 * (1 + Math.sin(i / 60.0));
            double open = close * (1 + 0.4 * wild * random.nextGaussian());
            double next = open * (1 + wild * random.nextGaussian() + 0.002 * Math.sin(i / 25.0));
            double high = Math.max(open, next) * (1 + 0.6 * wild * Math.abs(random.nextGaussian()));
            double low = Math.min(open, next) * (1 - 0.6 * wild * Math.abs(random.nextGaussian()));
            rows[i] = StrategyFixtures.row(text(open), text(high), text(low), text(next));
            close = next;
        }
        return rows;
    }

    private static String text(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static List<PatternMatch> inTheChart(PatternCategory category, PatternSettings settings) {
        double[][] prices = new double[4][MARKET.length];
        for (int i = 0; i < MARKET.length; i++) for (int k = 0; k < 4; k++) prices[k][i] = Double.parseDouble(MARKET[i][k]);
        return PatternRegistry.standard().detect(PatternSeries.of(prices[0], prices[1], prices[2], prices[3]), EnumSet.copyOf(PatternKind.of(category)), settings);
    }

    private static StrategyEngine engine(PatternSettings chart) {
        return new StrategyEngine(new Ta4jIndicatorEngine(), () -> chart);
    }

    private static List<StrategySignal> buys(StrategyEngine engine, StrategySpec spec) {
        Scenario scenario = Scenario.on(MARKET);
        return StrategyScan.all(engine, spec, scenario.at(scenario.end())).signals();
    }

    private static List<StrategySignal> sells(StrategyEngine engine, StrategySpec spec) {
        Scenario scenario = Scenario.on(MARKET);
        return StrategyScan.sells(engine, spec, scenario.at(scenario.end())).signals();
    }

    private static int number(PatternKind kind) {
        return PatternSignals.NUMBERED.indexOf(kind) + 1;
    }

    private static StrategyParameter parameter(String strategy, String key) {
        return Scenario.ENGINE.definition(strategy).orElseThrow().parameters().stream().filter(found -> found.key().equals(key)).findFirst().orElseThrow();
    }

    /** Confirmed patterns of the chart by their bar, from the first one a strategy decides at; a bar that says both is left out. */
    private static Map<Instant, Set<String>> expected(PatternCategory category, PatternDirection side, PatternSettings settings) {
        Map<Integer, Set<String>> wanted = new HashMap<>();
        Set<Integer> against = new TreeSet<>();
        int first = (category == PatternCategory.CANDLE ? PatternSignals.CANDLES_NEEDED : PatternSignals.FORMATION_NEEDED) - 1;
        for (PatternMatch match : inTheChart(category, settings)) {
            if (!match.confirmed() || match.resolvedIndex() < first || match.kind().frequent() || match.kind() == PatternKind.ELLIOTT_WAVE) continue;
            if (match.direction() == side) wanted.computeIfAbsent(match.resolvedIndex(), bar -> new TreeSet<>()).add(match.kind().label());
            else if (match.direction() != PatternDirection.NEUTRAL) against.add(match.resolvedIndex());
        }
        wanted.keySet().removeAll(against);
        return wanted.entrySet().stream().collect(Collectors.toMap(entry -> closeOf(entry.getKey()), Map.Entry::getValue));
    }

    // ── The same as in the chart ────────────────────────────────

    @Test void aSignalComesOnEveryPatternOfTheChartAndNamesIt() {
        for (PatternStrictness strictness : List.of(PatternStrictness.LOOSE, PatternStrictness.NORMAL)) {
            PatternSettings settings = PatternSettings.of(strictness);
            StrategyEngine engine = engine(settings);
            for (PatternCategory category : List.of(PatternCategory.CANDLE, PatternCategory.CHART)) {
                String id = category == PatternCategory.CANDLE ? CANDLES : FORMATIONS;
                same(expected(category, PatternDirection.BULLISH, settings), buys(engine, Scenario.spec(id)), id);
                same(expected(category, PatternDirection.BEARISH, settings), sells(engine, Scenario.spec(id)), id);
            }
        }
    }

    private static void same(Map<Instant, Set<String>> expected, List<StrategySignal> signals, String id) {
        assertFalse(expected.isEmpty(), id + ": the market shows nothing of the kind");
        assertEquals(new TreeSet<>(expected.keySet()), signals.stream().map(StrategySignal::confirmedAt).collect(Collectors.toCollection(TreeSet::new)), id);
        for (StrategySignal signal : signals) {
            String why = String.join(" ", signal.explanation());
            expected.get(signal.confirmedAt()).forEach(name -> assertTrue(why.contains(name), why + " does not name " + name));
            assertTrue(why.endsWith(id.equals(CANDLES) ? " erkannt." : " verlassen."), why);
        }
    }

    // ── What can be chosen ──────────────────────────────────────

    @Test void oneChosenPatternIsTheOnlyOneThatCounts() {
        PatternSettings loose = PatternSettings.of(PatternStrictness.LOOSE);
        StrategyEngine engine = engine(loose);
        Set<Instant> chart = inTheChart(PatternCategory.CANDLE, loose).stream().filter(match -> match.kind() == PatternKind.ENGULFING_BULLISH)
                .map(match -> closeOf(match.resolvedIndex())).collect(Collectors.toCollection(TreeSet::new));
        List<StrategySignal> buys = buys(engine, Scenario.with(Scenario.spec(CANDLES), "buyPattern", String.valueOf(number(PatternKind.ENGULFING_BULLISH))));
        assertFalse(buys.isEmpty());
        assertTrue(chart.containsAll(buys.stream().map(StrategySignal::confirmedAt).toList()));
        buys.forEach(signal -> assertTrue(signal.explanation().get(0).startsWith("Engulfing (bullisch) erkannt"), signal.explanation().toString()));

        // A candle that comes every few days counts only when it is asked for.
        String shadow = PatternKind.LONG_LOWER_SHADOW.label();
        assertTrue(buys(engine, Scenario.spec(CANDLES)).stream().noneMatch(signal -> signal.explanation().get(0).contains(shadow)));
        List<StrategySignal> shadows = buys(engine, Scenario.with(Scenario.spec(CANDLES), "buyPattern", String.valueOf(number(PatternKind.LONG_LOWER_SHADOW))));
        assertFalse(shadows.isEmpty());
        assertTrue(shadows.stream().allMatch(signal -> signal.explanation().get(0).startsWith(shadow)));
    }

    @Test void theListsOfferWhatFitsTheirSide() {
        List<String> buys = parameter(CANDLES, "buyPattern").choices().stream().map(StrategyParameter.Choice::label).toList();
        List<String> sells = parameter(CANDLES, "sellPattern").choices().stream().map(StrategyParameter.Choice::label).toList();
        assertEquals("jedem Kaufmuster", buys.get(0));
        assertEquals("jedem Verkaufsmuster", sells.get(0));
        assertTrue(buys.contains("Hammer") && !sells.contains("Hammer"));
        assertTrue(sells.contains("Shooting Star") && !buys.contains("Shooting Star"));
        assertFalse(buys.contains("Doji") || sells.contains("Doji"), "a Doji has no direction");

        // A triangle can be left on either side.
        for (String side : List.of("buyPattern", "sellPattern")) {
            assertTrue(parameter(FORMATIONS, side).choices().stream().anyMatch(choice -> choice.label().equals("Dreieck")), side);
        }
        assertEquals(List.of("wie im Chart", "Locker", "Normal", "Streng"),
                parameter(FORMATIONS, "strictness").choices().stream().map(StrategyParameter.Choice::label).toList());

        // The strategy that only sells does not ask what to buy on.
        StrategyDefinition exit = Scenario.ENGINE.definition(CatalogStrategyIds.exitOf(CANDLES)).orElseThrow();
        assertEquals(List.of("sellPattern", "strictness"), exit.parameters().stream().map(StrategyParameter::key).toList());
    }

    @Test void aNumberThatStandsForNothingIsRefused() {
        StrategySpec hammer = Scenario.with(Scenario.spec(CANDLES), "buyPattern", String.valueOf(number(PatternKind.HAMMER)));
        assertTrue(Scenario.ENGINE.validate(hammer).isEmpty());
        for (String wrong : List.of("99", "1.5", String.valueOf(number(PatternKind.SHOOTING_STAR)), String.valueOf(number(PatternKind.DOUBLE_BOTTOM)))) {
            List<Finding> findings = Scenario.ENGINE.validate(Scenario.with(Scenario.spec(CANDLES), "buyPattern", wrong));
            assertTrue(Finding.contains(findings, StrategyCodes.PARAMETER_RANGE), wrong);
            assertEquals("Kaufen bei: Die Auswahl " + wrong + " gibt es nicht.", findings.get(0).message());
        }
    }

    /** Plans and runs store these numbers. If this fails, the numbers were changed instead of new ones added at the end. */
    @Test void theNumbersOfThePatternsNeverChange() {
        assertEquals("bearish-flag bullish-flag cup-and-handle inverted-cup-and-handle double-bottom double-top head-and-shoulders "
                + "inverted-head-and-shoulders bearish-pennant bullish-pennant rectangle triangle triple-bottom triple-top falling-wedge rising-wedge "
                + "abandoned-baby-bearish abandoned-baby-bullish dark-cloud-cover doji-star-bearish doji-star-bullish downside-tasuki-gap "
                + "dragonfly-doji engulfing-bearish engulfing-bullish evening-doji-star evening-star falling-three-methods falling-window "
                + "gravestone-doji hammer hanging-man harami-bearish harami-bullish harami-cross-bearish harami-cross-bullish inverted-hammer "
                + "kicking-bearish kicking-bullish long-lower-shadow long-upper-shadow marubozu-black marubozu-white morning-doji-star morning-star "
                + "on-neck piercing rising-three-methods rising-window shooting-star three-black-crows three-white-soldiers tri-star-bearish "
                + "tri-star-bullish tweezer-bottom tweezer-top upside-tasuki-gap",
                PatternSignals.NUMBERED.stream().limit(57).map(PatternKind::id).collect(Collectors.joining(" ")));
        assertEquals(PatternSignals.NUMBERED.size(), Set.copyOf(PatternSignals.NUMBERED).size());
        // Every pattern with a direction can be chosen, and each formation that takes one when it is left.
        List<PatternKind> missing = new ArrayList<>(List.of(PatternKind.values()));
        missing.removeAll(PatternSignals.NUMBERED);
        assertEquals(List.of(PatternKind.ELLIOTT_WAVE, PatternKind.AUTO_TREND, PatternKind.DOJI, PatternKind.SPINNING_TOP_BLACK, PatternKind.SPINNING_TOP_WHITE), missing);
    }

    // ── Strictness ──────────────────────────────────────────────

    @Test void followsTheChartUntilAStrictnessIsChosen() {
        StrategyEngine loose = engine(PatternSettings.of(PatternStrictness.LOOSE));
        StrategyEngine strict = engine(PatternSettings.of(PatternStrictness.STRICT));
        StrategySpec asInTheChart = Scenario.spec(CANDLES);
        assertTrue(buys(loose, asInTheChart).size() > 2 * buys(strict, asInTheChart).size());
        StrategySpec chosen = Scenario.with(asInTheChart, "strictness", "1");
        assertEquals(buys(loose, asInTheChart).stream().map(StrategySignal::confirmedAt).toList(), buys(strict, chosen).stream().map(StrategySignal::confirmedAt).toList());
    }

    @Test void whatIsStoredSaysHowStrictlyThePatternsWereRecognised() {
        StrategySpec spec = Scenario.spec(CANDLES);
        assertEquals(new BigDecimal("3"), engine(PatternSettings.of(PatternStrictness.STRICT)).fixed(spec).parameters().get("strictness"));
        StrategySpec exit = Scenario.spec(CatalogStrategyIds.exitOf(FORMATIONS));
        assertEquals(new BigDecimal("1"), engine(PatternSettings.of(PatternStrictness.LOOSE)).fixed(exit).parameters().get("strictness"));
        // What was chosen stays, and a strategy without patterns has nothing to write down.
        StrategySpec chosen = Scenario.with(spec, "strictness", "2");
        assertSame(chosen, engine(PatternSettings.of(PatternStrictness.STRICT)).fixed(chosen));
        StrategySpec macd = Scenario.spec(CatalogStrategyIds.MACD);
        assertSame(macd, engine(PatternSettings.of(PatternStrictness.STRICT)).fixed(macd));

        // Tolerances of one's own: other tolerances are another version, and the spec stays valid.
        PatternSettings own = PatternSettings.defaults().with(PatternTolerance.LONG_BODY, 1.4);
        StrategySpec fixed = engine(own).fixed(spec);
        assertTrue(engine(own).validate(fixed).isEmpty(), engine(own).validate(fixed).toString());
        assertEquals(fixed, engine(own).fixed(spec));
        assertNotEquals(fixed.parameterVersion(), engine(own.with(PatternTolerance.LONG_BODY, 1.5)).fixed(spec).parameterVersion());
        assertEquals(buys(engine(own), spec).size(), buys(engine(own), fixed).size());
        // A run that goes on keeps what it was begun with.
        assertSame(fixed, engine(PatternSettings.defaults()).fixed(fixed));
    }
}
