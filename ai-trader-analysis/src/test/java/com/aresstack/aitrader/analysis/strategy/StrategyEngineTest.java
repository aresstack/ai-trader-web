package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.PatternMatch;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures.closeOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Catalogue, validation, versions and the replay guarantees (B11) through the public interface. */
class StrategyEngineTest {
    private final StrategyAnalysis analysis = StrategyModule.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()),
            new Ta4jIndicatorEngine());

    @Test void catalogueListsEveryStableIdWithRulesAndParameters() throws IllegalAccessException {
        Set<String> ids = new HashSet<>();
        for (Field field : StrategyIds.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) ids.add((String) field.get(null));
        }
        ids.addAll(CatalogStrategyIds.entries());
        CatalogStrategyIds.entries().forEach(id -> ids.add(CatalogStrategyIds.exitOf(id)));
        Set<String> listed = new HashSet<>();
        for (StrategyDefinition definition : analysis.catalog()) {
            listed.add(definition.id());
            assertFalse(definition.description().isBlank(), definition.id());
            assertFalse((definition.entryRule() + definition.exitRule()).isBlank(), definition.id());
            assertTrue(definition.issues().contains(37), definition.id());
            StrategySpec defaults = analysis.defaults(definition.id()).orElseThrow();
            assertEquals(definition.ruleVersion(), defaults.ruleVersion());
            assertTrue(analysis.validate(defaults).isEmpty(), definition.id());
            definition.parameters().forEach(parameter -> assertTrue(parameter.accepts(parameter.defaultValue()), parameter.key()));
        }
        assertEquals(ids, listed);
    }

    @Test void coverageNamesAllStrategiesOfTheTicketPlusTheRebound() {
        List<CoverageRow> rows = analysis.coverage();
        assertEquals(24, rows.size());
        for (int i = 0; i < rows.size(); i++) {
            CoverageRow row = rows.get(i);
            assertEquals(i + 1, row.number());
            assertFalse(row.note().isBlank(), row.name());
            assertEquals(row.status() == CoverageRow.Status.IMPLEMENTED, analysis.definition(row.strategyId()).isPresent(), row.name());
        }
        assertEquals(StrategyIds.S1_EVENT_REBOUND, rows.get(23).strategyId());
    }

    @Test void validationNamesWhatIsWrong() {
        StrategySpec s3 = Scenario.spec(StrategyIds.S3_BAND_REVERSION);
        assertTrue(Finding.contains(analysis.validate(new StrategySpec("nope", 1, null, AggregationPeriod.ONE_DAY, null)), StrategyCodes.UNKNOWN_STRATEGY));
        assertTrue(Finding.contains(analysis.validate(Scenario.with(s3, "period", "1")), StrategyCodes.PARAMETER_RANGE));
        assertTrue(Finding.contains(analysis.validate(Scenario.with(s3, "magic", "1")), StrategyCodes.PARAMETER_UNKNOWN));
        assertTrue(Finding.contains(analysis.validate(new StrategySpec(s3.strategyId(), 2, s3.parameters(), s3.signalInterval(), null)), StrategyCodes.RULE_VERSION));
        assertTrue(Finding.contains(analysis.validate(new StrategySpec(s3.strategyId(), 1, s3.parameters(), AggregationPeriod.ONE_SECOND, null)), StrategyCodes.INTERVAL));

        // An invalid spec or bars of another interval are never evaluated.
        StrategyEvaluation invalid = analysis.evaluate(Scenario.with(s3, "period", "1"), Scenario.on(StrategyFixtures.bandReversion()).at(closeOf(21)));
        assertFalse(invalid.complete());
        StrategyEvaluation otherInterval = analysis.evaluate(Scenario.spec(StrategyIds.S3_BAND_REVERSION, AggregationPeriod.ONE_HOUR),
                Scenario.on(StrategyFixtures.bandReversion()).at(closeOf(21)));
        assertTrue(Finding.contains(otherInterval.findings(), Finding.Codes.DATA_MISSING));
    }

    /** B11: a message fed in afterwards and different later bars leave the earlier decision as it was. */
    @Test void laterInformationDoesNotChangeAnEarlierDecision() {
        StrategySpec s1 = Scenario.spec(StrategyIds.S1_EVENT_REBOUND);
        TradePlan plan = StrategyFixtures.plan(StrategyFixtures.reboundThesisAt());
        Instant decision = closeOf(21);
        StrategyEvaluation then = Scenario.on(StrategyFixtures.rebound()).plan(plan).evaluate(s1, decision);
        assertEquals(1, then.signals().size());

        // Later: the thesis is refuted, and the history continues in two different ways.
        TradePlan refutedLater = StrategyFixtures.withState(plan, ThesisState.REFUTED, Scenario.minutesAfter(decision, 30), "nachträgliche Meldung");
        String[][] crash = TradingFixtures.concat(StrategyFixtures.rebound(), new String[][] {StrategyFixtures.row("99", "99", "90", "91"),
                StrategyFixtures.row("91", "92", "80", "81")});
        String[][] rally = TradingFixtures.concat(StrategyFixtures.rebound(), new String[][] {StrategyFixtures.row("99", "110", "99", "109"),
                StrategyFixtures.row("109", "120", "108", "119")});
        for (String[][] future : List.of(crash, rally)) {
            StrategyEvaluation replayed = Scenario.on(future).plan(refutedLater).evaluate(s1, decision);
            assertEquals(then.observations(), replayed.observations());
            assertEquals(then.signals(), replayed.signals());
        }
    }

    /** B11: changed parameters are a different version, with observation ids of their own. */
    @Test void changedParametersGiveANewVersionAndNewIds() {
        StrategySpec s1 = Scenario.spec(StrategyIds.S1_EVENT_REBOUND);
        StrategySpec wider = Scenario.with(s1, "dropPercent", "2.5");
        assertNotEquals(s1.parameterVersion(), wider.parameterVersion());
        assertEquals(s1.parameterVersion(), Scenario.with(s1, "dropPercent", "2.0").parameterVersion());
        Scenario scenario = Scenario.on(StrategyFixtures.rebound()).plan(StrategyFixtures.plan(StrategyFixtures.reboundThesisAt()));
        Observation first = Scenario.only(scenario.evaluate(s1));
        Observation second = Scenario.only(scenario.evaluate(wider));
        assertNotEquals(first.id(), second.id());
        assertEquals(1, scenario.evaluate(wider).signals().get(0).ruleVersion());
    }

    /** One pass over the history gives exactly what stepping through it bar by bar gives. */
    @Test void scanEqualsSteppingThroughTheHistory() {
        StrategySpec s3 = Scenario.spec(StrategyIds.S3_BAND_REVERSION);
        // Two separate setups without a plan: each is an event of its own.
        String[][] rows = TradingFixtures.concat(StrategyFixtures.bandReversion(), StrategyFixtures.swinging(20), StrategyFixtures.bandReversion());
        Scenario scenario = Scenario.on(rows);
        StrategyContext whole = scenario.at(scenario.end());
        List<StrategySignal> scanned = StrategyScan.all(analysis, s3, whole).signals();
        assertEquals(2, scanned.size());

        List<StrategySignal> stepped = new ArrayList<>();
        List<Observation> known = List.of();
        for (int bar = 0; bar < rows.length; bar++) {
            StrategyEvaluation step = analysis.evaluate(s3, scenario.known(known).at(closeOf(bar)));
            stepped.addAll(step.signals());
            known = step.observations();
        }
        assertEquals(scanned, stepped);

        // Any other implementation of the interface is stepped through and gives the same.
        StrategyAnalysis wrapped = wrap(analysis);
        assertEquals(scanned, StrategyScan.all(wrapped, s3, scenario.known(List.of()).at(scenario.end())).signals());
    }

    @Test void patternsAreDatedByTheirConfirmation() {
        BarSeries bars = StrategyFixtures.series(StrategyFixtures.doubleTop());
        Instant confirmed = closeOf(StrategyFixtures.DOUBLE_TOP_CONFIRMED);
        List<PatternMatch> before = analysis.patterns(bars, Scenario.minutesAfter(confirmed, -1));
        assertTrue(before.stream().noneMatch(match -> match.patternId().equals("double-top")));

        List<PatternMatch> after = analysis.patterns(bars, closeOf(StrategyFixtures.NECKLINE_BROKEN));
        PatternMatch top = after.stream().filter(match -> match.patternId().equals("double-top")).findFirst().orElseThrow();
        assertEquals(confirmed, top.confirmedAt());
        assertEquals(0, new BigDecimal("98").compareTo(top.levels().get("neckline")));
        assertEquals(3, top.points().size());
        PatternMatch broken = after.stream().filter(match -> match.patternId().equals("neckline-break")).findFirst().orElseThrow();
        assertEquals(closeOf(StrategyFixtures.NECKLINE_BROKEN), broken.confirmedAt());
        assertTrue(after.stream().anyMatch(match -> match.patternId().equals("swing-high")));
        assertTrue(after.stream().anyMatch(match -> match.patternId().equals("swing-low")));
        assertTrue(analysis.patterns(bars, StrategyFixtures.START).isEmpty());
    }

    private static StrategyAnalysis wrap(StrategyAnalysis inner) {
        return new StrategyAnalysis() {
            @Override public List<StrategyDefinition> catalog() { return inner.catalog(); }
            @Override public Optional<StrategyDefinition> definition(String strategyId) { return inner.definition(strategyId); }
            @Override public Optional<StrategySpec> defaults(String strategyId) { return inner.defaults(strategyId); }
            @Override public List<Finding> validate(StrategySpec spec) { return inner.validate(spec); }
            @Override public StrategyEvaluation evaluate(StrategySpec spec, StrategyContext context) { return inner.evaluate(spec, context); }
            @Override public List<PatternMatch> patterns(BarSeries bars, Instant asOf) { return inner.patterns(bars, asOf); }
            @Override public List<CoverageRow> coverage() { return inner.coverage(); }
        };
    }
}
