package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a beginner reads of a strategy: a name and one sentence, without a code and without jargon. */
class StrategyNamesTest {
    private static final Pattern CODE = Pattern.compile("\\b[SEK]\\d{1,2}\\b");
    private static final Pattern JARGON = Pattern.compile("(?i)\\b(long|short|EMA|SMA|ATR|RSI|MACD|SAR|bollinger|keltner|pivot|supertrend|stochasti\\w*|momentum|retest)\\b");

    @Test void everyStrategyHasAPlainNameAndOneSentence() {
        Set<String> names = new HashSet<>();
        for (StrategyDefinition definition : Scenario.ENGINE.catalog()) {
            String id = definition.id();
            assertTrue(names.add(definition.name()), "used twice: " + definition.name());
            assertTrue(definition.name().length() <= 40, definition.name());
            for (String text : List.of(definition.name(), definition.summary())) {
                assertFalse(CODE.matcher(text).find(), id + ": " + text);
                assertFalse(JARGON.matcher(text).find(), id + ": " + text);
            }
            assertTrue(definition.summary().endsWith("."), id + ": " + definition.summary());
            assertTrue(definition.summary().length() <= 120, id + ": " + definition.summary());
            // The code people know from books and from earlier versions stays findable.
            assertFalse(definition.code().isBlank(), id);
        }
        StrategyDefinition pullback = Scenario.ENGINE.definition(StrategyIds.S2_TREND_PULLBACK).orElseThrow();
        assertEquals("Rücksetzer im Aufwärtstrend", pullback.name());
        assertEquals("Kauft, wenn eine steigende Aktie kurz schwächelt.", pullback.summary());
        assertTrue(pullback.code().startsWith("S2 · "), pullback.code());
    }

    @Test void noTextOfTheCatalogueRefersToACode() {
        for (StrategyDefinition definition : Scenario.ENGINE.catalog()) {
            for (String text : List.of(definition.description(), definition.entryRule(), definition.exitRule())) {
                assertFalse(CODE.matcher(text).find(), definition.id() + ": " + text);
            }
        }
        for (CoverageRow row : Scenario.ENGINE.coverage()) assertFalse(CODE.matcher(row.note()).find(), row.toString());
    }
}
