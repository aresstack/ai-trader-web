package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.DerivativeFinderPort;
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
    @Test void cachesFormsAndRemembersTheLastResultPerFinder() {
        AtomicInteger formReads = new AtomicInteger();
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
                return List.of(new FinderOption("20735", "DAX PERFORMANCE INDEX"));
            }
        };
        DerivativeFinder finder = new DerivativeFinder(port);
        FinderForm form = finder.form(FinderKind.CERTIFICATES, "");
        assertEquals("KNOCKOUT", form.productType());
        assertEquals("Basiswert", form.underlyingField().orElseThrow().label());
        finder.form(FinderKind.CERTIFICATES, "");
        finder.form(FinderKind.CERTIFICATES, "KNOCKOUT");
        assertEquals(1, formReads.get(), "the form is read once per product type while valid");
        assertTrue(finder.lastResult(FinderKind.CERTIFICATES).isEmpty());
        FinderQuery query = new FinderQuery(FinderKind.CERTIFICATES, "KNOCKOUT", Map.of("TYPE", "CALL"), 2, "");
        FinderResultPage page = finder.search(query);
        assertEquals(2, page.page());
        assertTrue(page.hasNext());
        assertTrue(page.hasPrevious());
        assertEquals("12,5", page.hits().get(0).cell("Hebel"));
        assertEquals("DE000AB1CD23", page.hits().get(0).identifier(), "ISIN is preferred for the broker search");
        assertSame(page, finder.lastResult(FinderKind.CERTIFICATES).orElseThrow());
        assertTrue(finder.lastResult(FinderKind.WARRANTS).isEmpty(), "results are kept per finder");
        assertFalse(query.blank());
        assertTrue(new FinderQuery(FinderKind.WARRANTS, "", Map.of("X", " "), 1, "").blank());
        assertEquals(1, query.withSort("Hebel").page(), "a new sort starts at the first page");
        assertEquals("GEARING", page.sortKeys().get("Hebel"));
        assertTrue(finder.underlyings(FinderKind.WARRANTS, "da").isEmpty(), "the provider wants at least three characters");
        assertEquals("20735", finder.underlyings(FinderKind.WARRANTS, "dax").get(0).value());
    }
}
