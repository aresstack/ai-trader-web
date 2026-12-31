package com.aresstack.aitrader.application.context;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.sources.DataSource;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ContextToolsTest {
    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private final AtomicInteger asked = new AtomicInteger();

    private ExternalNewsPort source(String id, String label, ExternalNewsItem... items) {
        return new ExternalNewsPort() {
            @Override public String provider() { return id; }
            @Override public String label() { return label; }
            @Override public List<ExternalNewsItem> marketNews(Instant now) { throw new IllegalStateException("liefert nur Unternehmensmeldungen"); }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
                asked.incrementAndGet();
                return List.of(items);
            }
        };
    }

    private static ExternalNewsItem item(String provider, String title, String url, String time, String summary) {
        return new ExternalNewsItem(provider, NewsKind.NEWS, title, "Verlag", "en", url, Instant.parse(time), null, NOW,
                List.of(NewsLink.company("DEMO", true)), summary);
    }

    private String call(DeskToolbox toolbox, String tool, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) toolbox.find(tool).orElseThrow().handler().call(arguments)).text();
    }

    /** For whoever compares the sources, e.g. on why a share fell; the advisors' news come from the news desk. */
    @Test void everySourceAnswersOnItsOwnAndIsAskedOnce() {
        ExternalNewsPort first = source("eins", "Quelle Eins", item("eins", "Demo warns", "https://a.example.com/x", "2026-12-29T09:00:00Z", ""));
        ExternalNewsPort off = new ExternalNewsPort() {
            @Override public String provider() { return "zwei"; }
            @Override public String label() { return "Quelle Zwei"; }
            @Override public List<ExternalNewsItem> marketNews(Instant now) { return List.of(); }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) { throw new SwitchedOff("nicht eingerichtet"); }
        };
        MarketContext context = new MarketContext(() -> List.of(first, off), null, List.of(), null, null, Clock.fixed(NOW, ZoneOffset.UTC));
        List<MarketContext.Answer<ExternalNewsItem>> answers = context.news("demo", provider -> true);
        assertEquals(List.of("Demo warns"), answers.getFirst().items().stream().map(ExternalNewsItem::title).toList());
        assertEquals("nicht eingerichtet", answers.getLast().failure());
        context.news("DEMO", "eins"::equals);
        assertEquals(1, asked.get());
        assertEquals("liefert nur Unternehmensmeldungen", context.news("", "eins"::equals).getFirst().failure());
    }

    @Test void aFilingFoundByTheCompanyNameSaysThatItMayMeanAnotherCompany() throws Exception {
        ExternalNewsItem byName = new ExternalNewsItem("sec", NewsKind.NEWS, "Demo Farms sold", "Verlag", "en", "https://a.example.com/farm",
                Instant.parse("2026-12-29T10:00:00Z"), null, NOW, List.of(NewsLink.company("DEMO", false)), "");
        ExternalNewsItem bySymbol = item("sec", "Demo warns", "https://a.example.com/x", "2026-12-29T09:00:00Z", "");
        MarketContext context = new MarketContext(List::of, source("sec", "SEC-Pflichtmeldungen", byName, bySymbol), List.of(), null,
                null, Clock.fixed(NOW, ZoneOffset.UTC));
        DeskToolbox toolbox = new DeskToolbox();
        ContextTools.register(toolbox, context);

        String text = call(toolbox, "data_filings", Map.of("symbol", "DEMO"));

        String farm = text.lines().filter(line -> line.contains("Demo Farms sold")).findFirst().orElseThrow();
        String warns = text.lines().filter(line -> line.contains("Demo warns")).findFirst().orElseThrow();
        assertTrue(farm.contains("Zuordnung unsicher"), text);
        assertFalse(warns.contains("Zuordnung unsicher"), text);
    }

    @Test void ratesCarryThePublishersNoticeAndFilingsNeedASymbol() throws Exception {
        InterestRatesPort rates = new InterestRatesPort() {
            @Override public String provider() { return "bank"; }
            @Override public String label() { return "Bank"; }
            @Override public String notice() { return "Bedingungen der Bank gelten."; }
            @Override public List<RateQuote> recent(int days) {
                return List.of(new RateQuote("SOFR", "SOFR", "Tagesgeld", LocalDate.parse("2026-12-28"), 3.62, ""));
            }
        };
        DataSources sources = new DataSources(Clock.fixed(NOW, ZoneOffset.UTC));
        sources.add(new DataSource("bank", "Bank", DataSource.Group.RATES, "Zinsen", "frei"), null, null);
        MarketContext context = new MarketContext(List::of, source("sec", "SEC-Pflichtmeldungen"), List.of(Watched.rates(sources, rates)),
                null, sources, Clock.fixed(NOW, ZoneOffset.UTC));
        DeskToolbox toolbox = new DeskToolbox();
        ContextTools.register(toolbox, context);

        String text = call(toolbox, "data_rates", Map.of());
        assertTrue(text.contains("2026-12-28 | SOFR [SOFR] | 3.62 %") && text.contains("Bedingungen der Bank gelten."), text);
        assertTrue(call(toolbox, "data_filings", Map.of("symbol", "")).contains("US-Symbol"));
        assertTrue(call(toolbox, "data_filings", Map.of("symbol", "DEMO")).contains("keine Meldungen"));
        assertTrue(call(toolbox, "data_sources", Map.of()).contains("Bank [bank]: liefert | zuletzt: Zinssätze ("),
                "asking for the rates told the register that the bank delivers: " + call(toolbox, "data_sources", Map.of()));
        assertTrue(toolbox.find("data_news").isEmpty() && toolbox.find("data_article").isEmpty(), "the news are read where everybody reads them");
    }
}
