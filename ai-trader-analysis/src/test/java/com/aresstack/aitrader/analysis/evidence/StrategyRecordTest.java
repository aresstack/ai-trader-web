package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.strategy.PatternSignals;
import com.aresstack.aitrader.analysis.strategy.StrategyEngine;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which hit rate a strategy may show: its own, that of the one pattern it goes by, and when it is only the one of the usual settings. */
class StrategyRecordTest {
    private static final StrategyEngine ENGINE = new StrategyEngine(new Ta4jIndicatorEngine());
    private static final String CANDLES = CatalogStrategyIds.CANDLE_PATTERNS, FORMATIONS = CatalogStrategyIds.CHART_PATTERNS;

    private static StrategySpec usual(String strategy) {
        return ENGINE.defaults(strategy).orElseThrow();
    }

    private static StrategyRecord record(StrategySpec spec) {
        return StrategyRecord.of(ENGINE.definition(spec.strategyId()).orElseThrow(), spec).orElseThrow();
    }

    /** The settings with one entry of a list picked by its name. */
    private static StrategySpec picked(String strategy, String key, String label) {
        StrategyParameter parameter = ENGINE.definition(strategy).orElseThrow().parameters().stream().filter(found -> found.key().equals(key)).findFirst().orElseThrow();
        return usual(strategy).with(key, parameter.choices().stream().filter(choice -> choice.label().equals(label)).findFirst().orElseThrow().value());
    }

    @Test void withItsUsualSettingsAStrategyHasItsOwn() {
        assertEquals(new StrategyRecord(EvidenceIds.strategyBuy(CatalogStrategyIds.RSI), true), record(usual(CatalogStrategyIds.RSI)));
        assertEquals(new StrategyRecord(EvidenceIds.strategySell(CatalogStrategyIds.RSI), true), record(usual(CatalogStrategyIds.exitOf(CatalogStrategyIds.RSI))));
        assertEquals(new StrategyRecord(EvidenceIds.strategyBuy(CANDLES), true), record(usual(CANDLES)));
        // A rule that needs a position cannot be measured without one.
        assertEquals(Optional.empty(), StrategyRecord.of(ENGINE.definition(StrategyIds.E4_ATR_TRAIL).orElseThrow(), usual(StrategyIds.E4_ATR_TRAIL)));
    }

    @Test void oneChosenPatternHasTheRecordOfThatPattern() {
        assertEquals(new StrategyRecord(EvidenceIds.pattern("hammer"), true), record(picked(CANDLES, PatternSignals.BUY, "Hammer")));
        assertEquals(new StrategyRecord(EvidenceIds.pattern("shooting-star"), true),
                record(picked(CatalogStrategyIds.exitOf(CANDLES), PatternSignals.SELL, "Shooting Star")));
        // What it sells on does not change what it buys on.
        assertEquals(new StrategyRecord(EvidenceIds.strategyBuy(CANDLES), true), record(picked(CANDLES, PatternSignals.SELL, "Shooting Star")));
        // A formation counts when it is left, and one without a direction on the side of the trade.
        assertEquals(EvidenceIds.breakout("triangle", true), record(picked(FORMATIONS, PatternSignals.BUY, "Dreieck")).id());
        assertEquals(EvidenceIds.breakout("triangle", false), record(picked(CatalogStrategyIds.exitOf(FORMATIONS), PatternSignals.SELL, "Dreieck")).id());
    }

    @Test void otherNumbersWereNeverMeasured() {
        StrategySpec rsi = usual(CatalogStrategyIds.RSI);
        assertEquals(new StrategyRecord(EvidenceIds.strategyBuy(CatalogStrategyIds.RSI), false), record(rsi.with("period", new BigDecimal("9"))));
        assertTrue(record(rsi.with("period", new BigDecimal("14.0"))).asSet(), "the same number written differently");
        assertTrue(record(rsi.with("validBars", new BigDecimal("5"))).asSet(), "how long a signal is valid does not change when it comes");
    }

    @Test void aStrictnessIsTheUsualOneAsLongAsTheChartHasIt() {
        PatternSettings before = PatternRules.inForce();
        try {
            PatternRules.use(PatternSettings.of(PatternStrictness.NORMAL));
            StrategySpec normal = picked(CANDLES, PatternSignals.STRICTNESS, "Normal"), strict = picked(CANDLES, PatternSignals.STRICTNESS, "Streng");
            assertTrue(record(normal).asSet());
            assertFalse(record(strict).asSet());
            PatternRules.use(PatternSettings.of(PatternStrictness.STRICT));
            assertFalse(record(normal).asSet());
            assertTrue(record(strict).asSet());
            assertTrue(record(usual(CANDLES)).asSet(), "follows the chart");
        } finally {
            PatternRules.use(before);
        }
    }

    /** A record nobody measures would leave the window without a hit rate and nobody would notice. */
    @Test void whateverIsPickedIsMeasured() {
        Set<String> measured = SignalCatalog.standard().subjects().stream().map(subject -> subject.id()).collect(Collectors.toSet());
        for (String entry : CatalogStrategyIds.entries()) {
            for (String strategy : List.of(entry, CatalogStrategyIds.exitOf(entry))) {
                StrategyDefinition definition = ENGINE.definition(strategy).orElseThrow();
                assertTrue(measured.contains(record(usual(strategy)).id()), strategy);
                for (StrategyParameter parameter : definition.parameters()) for (StrategyParameter.Choice choice : parameter.choices()) {
                    StrategyRecord record = record(usual(strategy).with(parameter.key(), choice.value()));
                    assertTrue(measured.contains(record.id()), strategy + " with " + choice.label() + ": " + record.id());
                }
            }
        }
    }
}
