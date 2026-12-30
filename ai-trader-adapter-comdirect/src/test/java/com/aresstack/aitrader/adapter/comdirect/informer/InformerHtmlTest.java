package com.aresstack.aitrader.adapter.comdirect.informer;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InformerHtmlTest {
    @Test void readsWholeNumbersWithAndWithoutGrouping() {
        assertEquals(new BigDecimal("1234.56"), InformerHtml.figure("1234,56 EUR").orElseThrow().value());
        assertEquals("EUR", InformerHtml.figure("1234,56 EUR").orElseThrow().unit());
        assertEquals(new BigDecimal("110650"), InformerHtml.figure("110650").orElseThrow().value());
        assertEquals(new BigDecimal("110650"), InformerHtml.figure("110.650").orElseThrow().value());
        assertEquals(new BigDecimal("211.53"), InformerHtml.figure("211,53 Mrd. EUR").orElseThrow().value());
        assertEquals("Mrd. EUR", InformerHtml.figure("211,53 Mrd. EUR").orElseThrow().unit());
        assertEquals(0, new BigDecimal("2.23").compareTo(InformerHtml.figure("+2,23 %").orElseThrow().value()));
    }

    @Test void anAddressToKeepCarriesNothingOfTheLogin() {
        assertEquals("https://www.comdirect.de/inf/aktien/detail/analyse/analystenbewertung.html?ISIN=DE0000000001&ID_ANALYSE=9000001",
                InformerHtml.shareable("https://kunde.comdirect.de/inf/aktien/detail/analyse/analystenbewertung.html;jsessionid=AB12?ISIN=DE0000000001&SID=geheim&ID_ANALYSE=9000001"
                        + "&execution=e1s1&userToken=x&DEPOT_ID=4711#oben"));
        assertEquals("https://www.comdirect.de/inf/x.html?ID_NEWS=3f2b8c1e-5d6a-4b7c-9e8f-0a1b2c3d4e5f",
                InformerHtml.shareable("https://www.comdirect.de/inf/x.html?ID_NEWS=3f2b8c1e-5d6a-4b7c-9e8f-0a1b2c3d4e5f&x=a8Fk29dLs0Qm4Zt7Yw1Rb6Nc3"), "a long mixture of letters and digits is a session");
        assertEquals("", InformerHtml.shareable("javascript:open()"));
        assertEquals("", InformerHtml.shareable(null));
    }

    @Test void theLogHearsWhatAnAddressAsksForButNoValue() {
        assertEquals("Parameter ISIN, ID_ANALYSE, 2 weitere", InformerHtml.asked("https://kunde.comdirect.de/inf/x.html?ISIN=DE0000000001&SID=geheim&ID_ANALYSE=9&konto=1"));
        assertEquals("ohne Parameter", InformerHtml.asked("https://kunde.comdirect.de/inf/x.html"));
        assertEquals("kunde.comdirect.de/inf/x.html", InformerHtml.place("https://kunde.comdirect.de/inf/x.html;jsessionid=AB12?SID=geheim"));
        assertEquals("kunde.comdirect.de/inf/a b", InformerHtml.place("https://kunde.comdirect.de/inf/a b?SID=geheim"), "also when it is no proper address");
    }

    @Test void aHeadForSortingSaysItsWordOnce() {
        var table = org.jsoup.Jsoup.parse("<table><thead><tr><th><a><span>Datum</span> <span>Datum</span></a></th><th>Kurs/Kurs</th><th>Auf\u00adsichts\u00adrat</th></tr></thead>"
                + "<tbody><tr><td>1</td><td>2</td><td>3</td></tr></tbody></table>").selectFirst("table");
        assertEquals(java.util.List.of("Datum", "Kurs/Kurs", "Aufsichtsrat"), InformerHtml.section(table).columns());
    }

    @Test void aTableBelongsToTheHeadingRightAboveIt() {
        var page = org.jsoup.Jsoup.parse("<h3>Leitende Positionen</h3><h4>Vorstand (Management)</h4><p>--</p><h4>Aufsichtsrat</h4><table id=a><tr><td>x</td></tr></table>"
                + "<table id=b><thead><tr><th>Beteiligungen (an anderen Unternehmen)</th></tr></thead><tr><td>y</td></tr></table>");
        assertTrue(InformerHtml.tableOf(page, java.util.regex.Pattern.compile("Vorstand.*")).isEmpty(), "the next heading has a table, this one has none");
        assertEquals("a", InformerHtml.tableOf(page, java.util.regex.Pattern.compile("Aufsichtsrat")).orElseThrow().id());
        assertEquals("b", InformerHtml.tableOf(page, java.util.regex.Pattern.compile("Beteiligungen.*")).orElseThrow().id());
    }
}
