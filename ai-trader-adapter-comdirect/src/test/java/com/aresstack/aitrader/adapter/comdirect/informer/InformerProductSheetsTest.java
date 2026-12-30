package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The product page is delivered verbatim; a page about something else is no master data. Synthetic fixture only. */
class InformerProductSheetsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-02T09:30:00Z"), ZoneOffset.UTC);
    private static final InstrumentRef PRODUCT = new InstrumentRef("", "TEST01", "DE000TEST012", "TEST Discount-Call");

    @Test
    void readsEveryLabelledRowVerbatimInPageOrder() {
        FixtureBrowser browser = new FixtureBrowser(url -> url.endsWith("/inf/optionsscheine/DE000TEST012") ? "produktblatt-discount.html" : null, Map.of());
        ProductSheet sheet = new InformerProductSheets(() -> browser, CLOCK).read(PRODUCT).orElseThrow();

        assertEquals(InformerProductSheets.SOURCE, sheet.source());
        assertEquals("https://www.comdirect.de/inf/optionsscheine/DE000TEST012", sheet.sourceUrl());
        assertEquals(CLOCK.instant(), sheet.collectedAt());
        assertEquals("TEST Discount-Call auf Beispiel SE", sheet.field("Name"));
        assertEquals("Beispiel SE", sheet.field("Basiswert"));
        assertEquals("DE000TESTAG4", sheet.field("ISIN Basiswert"), "it stands in the link only");
        assertEquals("90,00 EUR", sheet.field("Basispreis"));
        assertEquals("110,00 EUR", sheet.field("Cap"));
        assertEquals("0,10", sheet.field("Bezugsverhältnis"), "the first row with a label wins");
        assertEquals("Test Emittent", sheet.field("Emittent"), "a trailing colon is not part of the label");
        assertEquals("101,35 EUR", sheet.field("Kurs Basiswert"));
        assertFalse(sheet.fields().containsKey("Ausübung"), "a placeholder is not a value");
        assertEquals(List.of("Name", "WKN", "ISIN", "Emittent"), List.copyOf(sheet.fields().keySet()).subList(0, 4));
    }

    @Test
    void triesTheCertificatePathAndTheSearchBeforeGivingUp() {
        FixtureBrowser browser = new FixtureBrowser(url -> null, Map.of());
        Optional<ProductSheet> sheet = new InformerProductSheets(() -> browser, CLOCK).read(PRODUCT);

        assertTrue(sheet.isEmpty());
        assertEquals(List.of("https://www.comdirect.de/inf/optionsscheine/DE000TEST012",
                "https://www.comdirect.de/inf/zertifikate/DE000TEST012",
                "https://www.comdirect.de/inf/search/all.html?SEARCH_VALUE=TEST01"), browser.visited);
    }

    @Test
    void pageAboutAnotherPaperIsNoSheet() {
        FixtureBrowser browser = new FixtureBrowser(url -> "produktblatt-discount.html", Map.of());
        InstrumentRef other = new InstrumentRef("", "TEST99", "DE000TEST999", "anderes Papier");

        assertTrue(new InformerProductSheets(() -> browser, CLOCK).read(other).isEmpty());
    }

    @Test
    void loginRedirectIsNoSheet() {
        FixtureBrowser browser = new FixtureBrowser(url -> "login:" + url, Map.of());

        assertTrue(new InformerProductSheets(() -> browser, CLOCK).read(PRODUCT).isEmpty());
    }
}
