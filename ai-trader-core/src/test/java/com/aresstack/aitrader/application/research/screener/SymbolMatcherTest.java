package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SymbolMatcherTest {
    private static Instrument stock(String id, String name, String isin, String symbol) {
        return new Instrument(id, name, "", "USD", isin, "", BigDecimal.ONE, List.of(), symbol, "Aktie");
    }

    private static ScreenerRow row(String symbol, String company) {
        return new ScreenerRow(1, symbol, "", company, EarningsDate.unknown(), Map.of());
    }

    @Test void uniqueSymbolIsAssigned() {
        var match = SymbolMatcher.match(row("ABCD", ""), List.of(stock("1", "Alpha Beta Corp", "US0000000001", "ABCD"),
                stock("2", "Abcdarium AG", "DE0000000002", "ABC")), Set.of());
        assertEquals("1", match.link().orElseThrow().instrumentId());
        assertEquals(SymbolLink.Origin.SYMBOL, match.link().get().origin());
    }

    /** S6-08: two securities fit the symbol; none is linked, both are offered. */
    @Test void ambiguousSymbolIsNotAssigned() {
        var match = SymbolMatcher.match(row("XYZ", ""), List.of(stock("1", "Xylo Zinc Inc", "US0000000011", "XYZ"),
                stock("2", "XY Zeta plc", "GB0000000012", "XYZ")), Set.of());
        assertTrue(match.link().isEmpty());
        assertTrue(match.ambiguous());
        assertEquals(2, match.candidates().size());
    }

    @Test void indexMembershipSinglesOutTheSecurity() {
        var match = SymbolMatcher.match(row("XYZ", ""), List.of(stock("1", "Xylo Zinc Inc", "US0000000011", "XYZ"),
                stock("2", "XY Zeta plc", "GB0000000012", "XYZ")), Set.of("US0000000011"));
        assertEquals("1", match.link().orElseThrow().instrumentId());
        assertEquals(SymbolLink.Origin.INDEX, match.link().get().origin());
    }

    @Test void withoutSymbolsTheSearchHitsAreOnlyOffered() {
        var match = SymbolMatcher.match(row("QRS", ""), List.of(stock("1", "Quarsa Inc", "US0000000021", ""),
                stock("2", "QRS Holding", "US0000000022", "")), Set.of());
        assertTrue(match.link().isEmpty());
        assertEquals(2, match.candidates().size());
    }

    @Test void companyNameDecidesBetweenShareClassesAndOtherTypesAreIgnored() {
        Instrument warrant = new Instrument("9", "Call auf Quarsa", "", "EUR", "DE0000000099", "", BigDecimal.ONE, List.of(), "QRS", "Optionsschein");
        var match = SymbolMatcher.match(row("QRS-B", "Quarsa Inc. Class B"), List.of(warrant,
                stock("1", "Quarsa Inc. B", "US0000000021", "QRS.B"), stock("2", "Quorum Systems", "US0000000022", "QRSB")), Set.of());
        assertEquals("1", match.link().orElseThrow().instrumentId());
        assertEquals(SymbolLink.Origin.NAME, match.link().get().origin());
    }

    @Test void sameSecurityUnderTwoIdsCountsOnce() {
        var match = SymbolMatcher.match(row("ABCD", ""), List.of(stock("1", "Alpha Beta Corp", "US0000000001", "ABCD"),
                stock("7", "Alpha Beta Corp", "US0000000001", "ABCD")), Set.of());
        assertEquals("1", match.link().orElseThrow().instrumentId());
    }
}
