package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.application.search.InstrumentSearchFilter.Field;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic search hits only; no provider data. */
class InstrumentSearchFilterTest {
    private static final Instrument SHARE = instrument("SYN1", "Synthetik Werke AG", "XS0000000011", "SYN001",
            "SYW", "Aktie", "ETR", "FRA");
    private static final Instrument FUND = instrument("SYN2", "Synthetik Welt Fonds", "XS0000000029", "SYN002",
            "", "Fonds", "ETR");
    private static final Instrument WARRANT = instrument("SYN3", "Call auf Synthetik Werke", "XS0000000037",
            "SYN003", "", "Optionsschein", "STG");
    private static final Instrument UNTYPED = instrument("SYN4", "Synthetik Rest", "", "SYN004", "", "", "FRA");
    private static final List<Instrument> ALL = List.of(SHARE, FUND, WARRANT, UNTYPED);

    @Test void noFilterKeepsEveryHitInProviderOrder() {
        InstrumentSearchFilter.Outcome outcome = InstrumentSearchFilter.NONE.apply(result(ALL), "synthetik");
        assertEquals(ALL, outcome.instruments());
        assertFalse(InstrumentSearchFilter.NONE.isActive());
        assertFalse(outcome.filteredOut());
    }

    @Test void filtersByTypeIgnoringCaseAndSkipsUntypedHits() {
        InstrumentSearchFilter filter = InstrumentSearchFilter.NONE.withType("aktie");
        assertEquals(List.of(SHARE), filter.apply(result(ALL), "synthetik").instruments());
    }

    @Test void filtersByExchangeId() {
        InstrumentSearchFilter filter = InstrumentSearchFilter.NONE.withExchange("FRA");
        assertEquals(List.of(SHARE, UNTYPED), filter.apply(result(ALL), "synthetik").instruments());
    }

    @Test void fallsBackToVenueTextWithoutExchangeIds() {
        Instrument demo = new Instrument("DEMO", "Demo AG", "Demo Xetra, Demo Frankfurt", "EUR");
        InstrumentSearchFilter filter = InstrumentSearchFilter.NONE.withExchange("Demo Frankfurt");
        assertEquals(List.of(demo), filter.apply(result(List.of(demo)), "demo").instruments());
        assertEquals(List.of("Demo Frankfurt", "Demo Xetra"), InstrumentSearchFilter.exchanges(List.of(demo)));
    }

    @Test void combinesTypeAndExchange() {
        InstrumentSearchFilter filter = InstrumentSearchFilter.NONE.withType("Aktie").withExchange("ETR");
        assertEquals(List.of(SHARE), filter.apply(result(ALL), "synthetik").instruments());
        assertEquals(2, filter.activeCount());
    }

    @Test void combinationWithoutHitIsReportedAsFilteredOut() {
        InstrumentSearchFilter filter = InstrumentSearchFilter.NONE.withType("Fonds").withExchange("STG");
        InstrumentSearchFilter.Outcome outcome = filter.apply(result(ALL), "synthetik");
        assertTrue(outcome.instruments().isEmpty());
        assertTrue(outcome.filteredOut());
        assertEquals(4, outcome.checked());
    }

    @Test void emptyProviderResultIsNotFilteredOut() {
        InstrumentSearchFilter filter = InstrumentSearchFilter.NONE.withType("Aktie");
        assertFalse(filter.apply(result(List.of()), "nichts").filteredOut());
    }

    @Test void restrictsQueryToWknIsinSymbolOrName() {
        InstrumentSearchResult hits = result(ALL);
        assertEquals(List.of(SHARE), InstrumentSearchFilter.NONE.withField(Field.WKN).apply(hits, "syn 001").instruments());
        assertEquals(List.of(FUND), InstrumentSearchFilter.NONE.withField(Field.ISIN).apply(hits, "xs0000000029").instruments());
        assertEquals(List.of(SHARE), InstrumentSearchFilter.NONE.withField(Field.SYMBOL).apply(hits, "syw").instruments());
        assertEquals(List.of(SHARE, WARRANT),
                InstrumentSearchFilter.NONE.withField(Field.NAME).apply(hits, "werke synthetik").instruments());
        assertTrue(InstrumentSearchFilter.NONE.withField(Field.ISIN).apply(hits, "SYN001").filteredOut());
    }

    @Test void reportsHitsTheFilterCouldNotCheck() {
        InstrumentSearchResult partial = new InstrumentSearchResult(List.of(SHARE), 150, List.of("SYN9"), 48);
        InstrumentSearchFilter.Outcome outcome = InstrumentSearchFilter.NONE.withType("Aktie").apply(partial, "x");
        assertEquals(1, outcome.checked());
        assertEquals(49, outcome.unchecked());
    }

    @Test void listsDistinctSortedTypesAndExchanges() {
        assertEquals(List.of("Aktie", "Fonds", "Optionsschein"), InstrumentSearchFilter.types(ALL));
        assertEquals(List.of("ETR", "FRA", "STG"), InstrumentSearchFilter.exchanges(ALL));
    }

    @Test void normalisesMissingValues() {
        InstrumentSearchFilter filter = new InstrumentSearchFilter(null, null, " ");
        assertEquals(InstrumentSearchFilter.NONE, filter);
        assertTrue(filter.apply(null, null).instruments().isEmpty());
    }

    private static InstrumentSearchResult result(List<Instrument> instruments) {
        return InstrumentSearchResult.of(instruments);
    }

    private static Instrument instrument(String id, String name, String isin, String wkn, String symbol,
                                         String type, String... exchanges) {
        return new Instrument(id, name, String.join(", ", exchanges), "EUR", isin, wkn, BigDecimal.ONE,
                List.of(exchanges), symbol, type);
    }
}
