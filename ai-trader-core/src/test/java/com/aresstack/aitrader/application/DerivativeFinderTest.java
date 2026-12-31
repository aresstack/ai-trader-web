package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DerivativeFinderTest {
    @Test void readsFormsAndUnderlyingsOnceAndRemembersWhatEverySearchFound() {
        AtomicInteger formReads = new AtomicInteger(), lookups = new AtomicInteger();
        DerivativeFinderPort port = new DerivativeFinderPort() {
            @Override public FinderForm form(FinderKind kind, String productType) {
                formReads.incrementAndGet();
                String resolved = productType.isEmpty() ? "KNOCKOUT" : productType;
                return new FinderForm(kind, resolved, List.of(new FinderOption("KNOCKOUT", "Knock-Out")),
                        List.of(new FinderField("UNDERLYING", "Basiswert", FinderField.Type.UNDERLYING, List.of(), "", "", ""),
                                new FinderField("TYPE", "Typ", FinderField.Type.CHOICE,
                                        List.of(new FinderOption("CALL", "Call"), new FinderOption("PUT", "Put")), "", "", "")),
                        Instant.now(), "Test", "https://example.test/finder");
            }

            @Override public FinderResultPage search(FinderQuery query) {
                return new FinderResultPage(query, List.of("WKN", "Name", "Hebel"), Map.of("Hebel", "GEARING"), "ca. 55 Treffer",
                        List.of(new DerivativeHit("AB1CD2", "DE000AB1CD23", "Call auf DAX", "", Map.of("Hebel", "12,5"))),
                        query.page(), 3, 55, Instant.now(), "Test", "https://example.test/result", null);
            }

            @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
                lookups.incrementAndGet();
                return text.equalsIgnoreCase("dax") ? List.of(new FinderOption("20735", "DAX PERFORMANCE INDEX")) : List.of();
            }
        };
        DerivativeFinder finder = new DerivativeFinder(port);
        FinderForm form = finder.form(FinderKind.CERTIFICATES, "");
        assertEquals("KNOCKOUT", form.productType());
        assertEquals("Basiswert", form.underlyingField().orElseThrow().label());
        finder.form(FinderKind.CERTIFICATES, "");
        finder.form(FinderKind.CERTIFICATES, "KNOCKOUT");
        assertEquals(1, formReads.get(), "the form is read once per product type while valid");
        FinderQuery query = new FinderQuery(FinderKind.CERTIFICATES, "KNOCKOUT", Map.of("TYPE", "CALL"), 2, "");
        assertTrue(finder.known(query).isEmpty());
        FinderResultPage page = finder.search(query);
        assertEquals(2, page.page());
        assertTrue(page.hasNext());
        assertTrue(page.hasPrevious());
        assertEquals("12,5", page.hits().get(0).cell("Hebel"));
        assertEquals("DE000AB1CD23", page.hits().get(0).identifier(), "ISIN is preferred for the broker search");
        assertSame(page, finder.known(new FinderQuery(FinderKind.CERTIFICATES, "KNOCKOUT", Map.of("TYPE", "CALL"), 2, "")).orElseThrow(), "the same criteria again");
        assertTrue(finder.known(query.withPage(1)).isEmpty(), "another page is another question");
        assertTrue(finder.known(query.withSort("Hebel")).isEmpty());
        finder.look(query.withPage(3));
        assertTrue(finder.known(query.withPage(3)).isEmpty(), "whoever looks keeps it himself");
        assertFalse(query.blank());
        assertTrue(new FinderQuery(FinderKind.WARRANTS, "", Map.of("X", " "), 1, "").blank());
        assertEquals(1, query.withSort("Hebel").page(), "a new sort starts at the first page");
        assertEquals("GEARING", page.sortKeys().get("Hebel"));
        assertTrue(finder.underlyings(FinderKind.WARRANTS, "da").isEmpty(), "the provider wants at least three characters");
        assertEquals(0, lookups.get());
        assertEquals("20735", finder.underlyings(FinderKind.WARRANTS, "dax").get(0).value());
        assertEquals("20735", finder.underlyings(FinderKind.WARRANTS, " DAX ").get(0).value());
        assertEquals(1, lookups.get(), "who stands behind a name does not change");
        finder.underlyings(FinderKind.CERTIFICATES, "dax");
        assertEquals(2, lookups.get(), "each finder numbers for itself");
        finder.underlyings(FinderKind.WARRANTS, "nobody");
        finder.underlyings(FinderKind.WARRANTS, "nobody");
        assertEquals(4, lookups.get(), "nothing found may be the provider's fault and is asked again");
    }

    @Test void findsAShareByItsNumbersAndOfSeveralCompaniesOnlyTheOneThatIsCalledExactlySo() {
        Map<String, List<FinderOption>> known = Map.of("DE000DEMOA10", List.of(new FinderOption("1", "Demo Industrie")),
                "ARVENIX", List.of(new FinderOption("2", "Arvenix Holding"), new FinderOption("3", "Arvenix")),
                "VELTRA", List.of(new FinderOption("4", "Veltra Energy"), new FinderOption("5", "Veltra Foods")),
                "WIDEN POWER", List.of(new FinderOption("6", "Widen Power Corp. Registered Shares DL -,01"), new FinderOption("7", "Widen Power Partners")));
        DerivativeFinderPort port = new DerivativeFinderPort() {
            @Override public FinderForm form(FinderKind kind, String productType) {
                throw new IllegalStateException("not asked");
            }

            @Override public FinderResultPage search(FinderQuery query) {
                throw new IllegalStateException("not asked");
            }

            @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
                return known.getOrDefault(text.toUpperCase(java.util.Locale.ROOT), List.of());
            }
        };
        DerivativeFinder finder = new DerivativeFinder(port);
        assertEquals("1", finder.underlying(FinderKind.WARRANTS, share("DE000DEMOA10", "DEMOA1", "Demo Industrie AG")).orElseThrow().value());
        assertEquals("3", finder.underlying(FinderKind.WARRANTS, share("US0000DEMO01", "DEMO01", "Arvenix")).orElseThrow().value());
        assertTrue(finder.underlying(FinderKind.WARRANTS, share("US0000DEMO02", "DEMO02", "Veltra")).isEmpty(), "either of the two may be meant");
        assertEquals(2, finder.underlyings(FinderKind.WARRANTS, "Veltra").size(), "the user can choose");
        assertTrue(finder.underlying(FinderKind.WARRANTS, share("", "", "")).isEmpty());
        // Without its numbers a company is known by its name, however its legal form is written.
        assertEquals("6", finder.underlying(FinderKind.WARRANTS, share("US0000DEMO03", "DEMO03", "Widen Power Corporation")).orElseThrow().value());
        assertEquals(2, finder.candidates(FinderKind.WARRANTS, share("", "", "Widen Power Corporation")).size());
    }

    private static Instrument share(String isin, String wkn, String name) {
        return new Instrument("DEMO-" + wkn, name, "", "EUR", isin, wkn, null, List.of());
    }

    @Test void aFailedSearchIsNotRememberedAndTheOldestAreForgotten() {
        DerivativeFinderPort port = new DerivativeFinderPort() {
            @Override public FinderForm form(FinderKind kind, String productType) {
                throw new IllegalStateException("not asked");
            }

            @Override public FinderResultPage search(FinderQuery query) {
                String error = query.sort().equals("broken") ? "Keine Antwort" : null;
                return new FinderResultPage(query, List.of(), Map.of(), "", List.of(), query.page(), 0, null, Instant.now(), "Test", "", error);
            }

            @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
                return List.of();
            }
        };
        DerivativeFinder finder = new DerivativeFinder(port);
        FinderQuery query = new FinderQuery(FinderKind.WARRANTS, "", Map.of("TYPE", "CALL"), 1, "");
        finder.search(query);
        assertTrue(finder.search(query.withSort("broken")).failed());
        assertTrue(finder.known(query.withSort("broken")).isEmpty());
        for (int page = 2; page <= 80; page++) finder.search(query.withPage(page));
        assertTrue(finder.known(query).isPresent());
        finder.search(query.withPage(81));
        assertTrue(finder.known(query).isPresent(), "looked at just now");
        assertTrue(finder.known(query.withPage(2)).isEmpty());
    }
}
