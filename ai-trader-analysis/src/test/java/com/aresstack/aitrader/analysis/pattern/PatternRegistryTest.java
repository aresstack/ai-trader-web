package com.aresstack.aitrader.analysis.pattern;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatternRegistryTest {
    @Test void theStandardRegistryCoversTheWholeCatalogueOfIssue32() {
        assertEquals(EnumSet.allOf(PatternKind.class), PatternRegistry.standard().supported());
        assertEquals(17, PatternKind.of(PatternCategory.CHART).size());
        assertEquals(44, PatternKind.of(PatternCategory.CANDLE).size());
        assertEquals(List.of(PatternKind.AUTO_TREND), PatternKind.of(PatternCategory.TREND));
    }

    @Test void idsAreUniqueAndFindTheirKind() {
        Set<String> ids = new HashSet<>();
        for (PatternKind kind : PatternKind.values()) {
            assertTrue(ids.add(kind.id()), kind.id());
            assertEquals(kind, PatternKind.byId(kind.id()).orElseThrow());
        }
        assertTrue(PatternKind.byId("unknown").isEmpty());
    }

    @Test void theDefaultSelectionLeavesOutOnlyTheShapesThatOccurOnEveryOtherCandle() {
        List<PatternKind> defaults = PatternKind.defaults();
        assertTrue(defaults.containsAll(PatternKind.of(PatternCategory.CHART)));
        assertTrue(defaults.contains(PatternKind.AUTO_TREND));
        assertTrue(defaults.contains(PatternKind.HAMMER));
        assertFalse(defaults.contains(PatternKind.DOJI));
        assertFalse(defaults.contains(PatternKind.SPINNING_TOP_WHITE));
    }

    @Test void searchFindsGermanAndEnglishNames() {
        assertTrue(PatternKind.search("kopf").contains(PatternKind.HEAD_AND_SHOULDERS));
        assertTrue(PatternKind.search("head").contains(PatternKind.HEAD_AND_SHOULDERS));
        assertTrue(PatternKind.search("  ").size() == PatternKind.values().length);
        assertTrue(PatternKind.search("gibt es nicht").isEmpty());
    }

    @Test void matchesComeOrderedByTheCloseThatMadeThemKnownAndOnlyForWantedKinds() {
        PatternSeries series = PatternFixtures.path(95, 6, 90, 20, 110, 8, 104, 8, 110.5, 14, 98);
        PatternRegistry registry = PatternRegistry.standard();
        List<PatternMatch> all = registry.detect(series, EnumSet.allOf(PatternKind.class));
        for (int k = 1; k < all.size(); k++) assertTrue(all.get(k - 1).knownIndex() <= all.get(k).knownIndex());
        assertTrue(registry.detect(series, EnumSet.noneOf(PatternKind.class)).isEmpty());
        assertTrue(registry.detect(series, EnumSet.of(PatternKind.DOUBLE_TOP)).stream().allMatch(match -> match.kind() == PatternKind.DOUBLE_TOP));
        assertTrue(registry.detect(PatternSeries.of(List.of()), EnumSet.allOf(PatternKind.class)).isEmpty());
    }

    @Test void theRunningCandleOfALiveChartIsLeftOut() {
        java.math.BigDecimal p = java.math.BigDecimal.TEN;
        List<com.aresstack.aitrader.domain.Candle> candles = List.of(
                new com.aresstack.aitrader.domain.Candle(java.time.Instant.EPOCH, p, p, p, p, 1),
                new com.aresstack.aitrader.domain.Candle(java.time.Instant.EPOCH.plusSeconds(60), p, p, p, p, 1));
        assertEquals(1, PatternSeries.of(candles, 1).size());
        assertEquals(2, PatternSeries.of(candles).size());
    }
}
