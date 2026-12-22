package com.aresstack.aitrader.adapter.comdirect.etf;

import com.aresstack.aitrader.adapter.comdirect.informer.BrowserBridge;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The readers of comdirect's public fund pages against synthetic pages. The pages are made up:
 * they show the kinds of markup the readers understand, not the provider's real layout, which
 * only a reading on the user's machine confirms.
 */
class ComdirectEtfReadersTest {
    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final String ACC = "DEMO00000011";
    private static final String DIST = "DEMO00000037";

    /** A browser that answers every address with the page the function names; null is an empty page. */
    private static final class Pages implements BrowserBridge {
        private final Function<String, String> pages;
        final List<String> visited = new ArrayList<>();
        private String url = "";
        private String html = "";

        Pages(Function<String, String> pages) {
            this.pages = pages;
        }

        @Override public void navigate(String target) {
            visited.add(target);
            url = target;
            String page = pages.apply(target);
            html = page == null ? "<html><body><h1>Seite nicht gefunden</h1></body></html>" : page;
        }

        @Override public String evaluate(String expression) { throw new UnsupportedOperationException(); }
        @Override public String content() { return html; }
        @Override public String currentUrl() { return url; }
    }

    private static final String TABLE_PAGE = """
            <html><body><h1>Demo Core MSCI World UCITS ETF USD (Acc)</h1><p>WKN DEMO01 · ISIN DEMO00000011</p>
            <table><tr><th>Stammdaten</th></tr>
              <tr><td>Fondsgesellschaft</td><td>Demo Asset Management</td></tr>
              <tr><td>Benchmark:</td><td>MSCI World Index</td></tr>
              <tr><td>Laufende Kosten (TER)</td><td>0,20&nbsp;%</td></tr>
              <tr><td>Fondsvolumen</td><td>71.234,50 Mio. USD</td></tr>
              <tr><td>Ertragsverwendung</td><td>Thesaurierend</td></tr>
              <tr><td>Replikationsmethode</td><td>Physisch (optimiertes Sampling)</td></tr>
              <tr><td>Fondswährung</td><td>USD</td></tr>
              <tr><td>Fondsdomizil</td><td>Irland</td></tr>
              <tr><td>Auflagedatum</td><td>--</td></tr>
            </table></body></html>""";

    private static final String LIST_PAGE = """
            <html><body><h1>Demo MSCI World UCITS ETF USD (Dist)</h1><p>ISIN: DEMO00000037</p>
            <dl><dt>Vergleichsindex</dt><dd>MSCI World</dd>
                <dt>Gesamtkostenquote</dt><dd>0,12% p.a.</dd>
                <dt>Fondsvermögen</dt><dd>EUR 2,3 Mrd.</dd>
                <dt>Ausschüttungsart</dt><dd>ausschüttend</dd>
                <dt>Abbildungsart</dt><dd>synthetisch (Swap)</dd>
                <dt>UCITS-konform</dt><dd>Ja</dd></dl></body></html>""";

    @Test void statedMasterDataIsReadFromTableRowsAndFromDefinitionLists() {
        Pages browser = new Pages(url -> url.endsWith("/inf/etfs/" + ACC) ? TABLE_PAGE : url.endsWith("/inf/etfs/" + DIST) ? LIST_PAGE : null);
        ComdirectEtfPages pages = new ComdirectEtfPages(() -> browser, Clock.fixed(NOW, ZoneOffset.UTC));

        EtfMasterDataPort.Batch batch = pages.read(List.of(ACC, DIST));

        EtfMasterFacts acc = batch.facts().get(ACC);
        assertEquals("Demo Core MSCI World UCITS ETF USD (Acc)", acc.name());
        assertEquals("Demo Asset Management", acc.provider());
        assertEquals("MSCI World Index", acc.benchmark());
        assertEquals(new BigDecimal("0.20"), acc.ongoingCharges());
        assertTrue(Money.of("71234500000", "USD").sameValue(acc.fundVolume()));
        assertEquals(EtfProduct.Distribution.ACCUMULATING, acc.distribution());
        assertEquals(EtfProduct.Replication.SAMPLING, acc.replication());
        assertEquals("USD", acc.fundCurrency());
        assertEquals(EtfProduct.Ucits.UNKNOWN, acc.ucits(), "what the page does not state stays unknown");
        assertFalse(acc.stated().containsKey("Auflagedatum"));
        assertEquals("0,20 %", acc.stated().get("Laufende Kosten"));
        assertEquals(NOW, acc.readAt());

        EtfMasterFacts dist = batch.facts().get(DIST);
        assertEquals(new BigDecimal("0.12"), dist.ongoingCharges());
        assertTrue(Money.of("2300000000", "EUR").sameValue(dist.fundVolume()));
        assertEquals(EtfProduct.Distribution.DISTRIBUTING, dist.distribution());
        assertEquals(EtfProduct.Replication.SYNTHETIC, dist.replication());
        assertEquals(EtfProduct.Ucits.YES, dist.ucits());
        assertTrue(batch.failures().isEmpty());
        assertEquals(2, browser.visited.size(), "one page per share class when the first address answers");
    }

    @Test void aShareClassWithoutAPageFailsAloneAndTheNextAddressIsTried() {
        Pages browser = new Pages(url -> url.contains("/inf/fonds/" + ACC) ? TABLE_PAGE : null);
        // (the first address answers with "not found" and the second with the fund's page)
        ComdirectEtfPages pages = new ComdirectEtfPages(() -> browser, Clock.fixed(NOW, ZoneOffset.UTC));

        EtfMasterDataPort.Batch batch = pages.read(List.of("DEMO00000094", ACC));

        assertEquals(List.of(ACC), List.copyOf(batch.facts().keySet()));
        assertEquals("Die Seite nennt keine erkennbaren Stammdaten.", batch.failures().get("DEMO00000094"));
        assertTrue(browser.visited.contains("https://www.comdirect.de/inf/etfs/" + ACC));
        assertTrue(browser.visited.contains("https://www.comdirect.de/inf/fonds/" + ACC));
    }

    @Test void valuesThatAreNoPlausibleFiguresStayUnknown() {
        assertNull(EtfPageText.percent("0,20"), "a percentage needs its sign");
        assertNull(EtfPageText.percent("25 %"), "no yearly charge");
        assertNull(EtfPageText.amount("71,2 Mrd."), "an amount needs a currency");
        assertTrue(Money.of("512300000", "EUR").sameValue(EtfPageText.amount("512,3 Mio. €")));
        assertEquals(EtfProduct.Replication.PHYSICAL, EtfPageText.replication("Vollständige Replikation"));
        assertEquals(EtfProduct.Replication.UNKNOWN, EtfPageText.replication("siehe Prospekt"));
        assertEquals(EtfProduct.Ucits.NO, EtfPageText.ucits("Nein"));
        assertEquals(EtfProduct.Ucits.NO, EtfPageText.ucits("nicht konform"), "a denial that contains the word for yes");
        assertEquals(EtfProduct.Ucits.NO, EtfPageText.ucits("Nein, nicht UCITS-konform"));
        assertEquals(EtfProduct.Ucits.YES, EtfPageText.ucits("UCITS-konform"));
    }

    @Test void onlyThePageOfTheAskedShareClassIsReadNeverAListOrAnotherFundsPage() {
        // Another fund's page, a search result that lists the asked fund among others, and the fund's own page with a list of related funds.
        String related = TABLE_PAGE.replace("</table>", "</table><table><tr><td data-label=\"Name\"><a href=\"/inf/etfs/DEMO00000037\">Demo MSCI World UCITS ETF USD (Dist)</a></td>"
                + "<td data-label=\"Laufende Kosten\">0,45 %</td></tr></table>");
        Pages browser = new Pages(url -> url.endsWith("/inf/etfs/DEMO00000094") ? TABLE_PAGE : url.endsWith("/inf/fonds/DEMO00000094") ? RESULTS
                : url.endsWith("/inf/etfs/" + ACC) ? related : null);
        ComdirectEtfPages pages = new ComdirectEtfPages(() -> browser, Clock.fixed(NOW, ZoneOffset.UTC));

        EtfMasterDataPort.Batch batch = pages.read(List.of("DEMO00000094", ACC));

        assertEquals(List.of(ACC), List.copyOf(batch.facts().keySet()), "no other fund's values are taken for the asked one");
        assertEquals(new BigDecimal("0.20"), batch.facts().get(ACC).ongoingCharges(), "the list of related funds is not the page's master data");
        assertFalse(ComdirectEtfPages.DEFAULT_ADDRESSES.stream().anyMatch(address -> address.contains("search")));
    }

    @Test void aPositiveHitCountIsNoEmptyResultAndAFailingAddressLeavesTheNextItsTurn() {
        Pages unknown = new Pages(url -> "<html><body><p>10 Treffer</p><div>Neue Darstellung</div></body></html>");
        assertThrows(IllegalStateException.class, () -> new ComdirectEtfSearch(() -> unknown).find("MSCI World"));
        assertEquals(2, unknown.visited.size());
        assertTrue(new ComdirectEtfSearch(() -> new Pages(url -> "<html><body><p>0 Treffer</p></body></html>")).find("Nichts").isEmpty());

        Pages flaky = new Pages(url -> {
            if (url.contains("/inf/search/")) throw new IllegalStateException("Zeitüberschreitung");
            return RESULTS;
        });
        assertEquals(2, new ComdirectEtfSearch(() -> flaky).find("MSCI World").size(), "the second address answers after the first failed");
        Pages down = new Pages(url -> {
            throw new IllegalStateException("Zeitüberschreitung");
        });
        assertEquals("Zeitüberschreitung", assertThrows(IllegalStateException.class, () -> new ComdirectEtfSearch(() -> down).find("MSCI World")).getMessage());
    }

    private static final String RESULTS = """
            <html><body><table><thead><tr><th>Name</th><th>ISIN</th><th>WKN</th><th>TER</th></tr></thead><tbody>
              <tr><td data-label="Name"><a href="/inf/etfs/DEMO00000011" title="Demo Core MSCI World UCITS ETF USD (Acc)">Demo Core MSCI Wo...</a></td>
                  <td data-label="ISIN">DEMO00000011</td><td data-label="WKN">DEMO01</td><td data-label="Laufende Kosten">0,20 %</td>
                  <td data-label="Fondsvolumen">71,2 Mrd. USD</td></tr>
              <tr><td data-label="Name"><a href="/inf/etfs/detail/uebersicht.html?ID_NOTATION=1">Demo MSCI World UCITS ETF USD (Dist)</a></td>
                  <td data-label="ISIN">DEMO00000037</td><td data-label="WKN">DEMO03</td><td data-label="Laufende Kosten">--</td></tr>
              <tr><td data-label="Name"><a href="/inf/etfs/DEMO00000011">Demo Core MSCI World UCITS ETF USD (Acc)</a></td><td data-label="ISIN">DEMO00000011</td></tr>
              <tr><td data-label="Name"><a href="/inf/aktien/DEMO00000128">Demo World AG</a></td><td data-label="ISIN">DEMO00000128</td></tr>
            </tbody></table></body></html>""";

    @Test void theSearchReadsEveryRowThatLinksAFundPageOncePerIsin() {
        Pages browser = new Pages(url -> url.contains("SEARCH_VALUE=MSCI+World") ? RESULTS : null);

        List<EtfRawRow> rows = new ComdirectEtfSearch(() -> browser).find(" MSCI World ");

        assertEquals(List.of("DEMO00000011", "DEMO00000037"), rows.stream().map(EtfRawRow::isin).toList());
        assertEquals("Demo Core MSCI World UCITS ETF USD (Acc)", rows.get(0).name(), "the full name of a shortened link");
        assertEquals("DEMO01", rows.get(0).wkn());
        assertEquals(new BigDecimal("0.20"), rows.get(0).ongoingCharges());
        assertTrue(Money.of("71200000000", "USD").sameValue(rows.get(0).fundVolume()));
        assertNull(rows.get(1).ongoingCharges());
        assertEquals("--", rows.get(1).cells().get("Laufende Kosten"), "the cells stay as the page shows them");
    }

    @Test void aPageThatSaysNoHitsIsEmptyAndAnUnknownLayoutIsAFailure() {
        ComdirectEtfSearch none = new ComdirectEtfSearch(() -> new Pages(url -> "<html><body><p>Leider keine Treffer gefunden.</p></body></html>"));
        assertTrue(none.find("Nichts").isEmpty());

        Pages changed = new Pages(url -> "<html><body><div class=\"grid\">Neue Darstellung</div></body></html>");
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> new ComdirectEtfSearch(() -> changed).find("MSCI World"));
        assertEquals("Die Trefferliste wurde auf der Seite nicht erkannt.", failure.getMessage());
        assertEquals(2, changed.visited.size(), "every address was tried before giving up");
    }
}
