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

    @Test void newsNameEverySourceMergeDuplicatesAndAreAskedOnce() throws Exception {
        ExternalNewsPort first = source("eins", "Quelle Eins", item("eins", "Demo warns", "https://a.example.com/x?utm_source=q", "2026-12-29T09:00:00Z", "Auszug | Stimmung DEMO -0.60"));
        ExternalNewsPort second = source("zwei", "Quelle Zwei", item("zwei", "Demo warns", "https://a.example.com/x", "2026-12-29T09:00:00Z", ""),
                item("zwei", "Demo answers", "https://b.example.com/y", "2026-12-29T11:00:00Z", ""));
        ExternalNewsPort off = new ExternalNewsPort() {
            @Override public String provider() { return "drei"; }
            @Override public String label() { return "Quelle Drei"; }
            @Override public List<ExternalNewsItem> marketNews(Instant now) { return List.of(); }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) { throw new SwitchedOff("nicht eingerichtet"); }
        };
        MarketContext context = new MarketContext(() -> List.of(first, second, off), null, List.of(), null, null,
                Clock.fixed(NOW, ZoneOffset.UTC));
        DeskToolbox toolbox = new DeskToolbox();
        ContextTools.register(toolbox, context);

        String text = call(toolbox, "data_news", Map.of("symbol", "demo"));

        assertTrue(text.startsWith("Meldungen zu DEMO"), text);
        assertTrue(text.contains("Quelle Eins: 1 Meldungen") && text.contains("Quelle Drei: nichts, weil: nicht eingerichtet"), text);
        assertEquals(1, text.split("Demo warns", -1).length - 1, text);
        assertTrue(text.indexOf("Demo answers") < text.indexOf("Demo warns"), text);
        assertTrue(text.contains("Stimmung DEMO -0.60"), text);
        call(toolbox, "data_news", Map.of("symbol", "DEMO"));
        assertEquals(2, asked.get());
        assertTrue(call(toolbox, "data_news", Map.of()).contains("Quelle Eins: nichts, weil: liefert nur Unternehmensmeldungen"));
    }

    @Test void aHeadlineFoundByTheCompanyNameSaysThatItMayMeanAnotherCompany() throws Exception {
        ExternalNewsItem byName = new ExternalNewsItem("eins", NewsKind.NEWS, "Demo Farms sold", "Verlag", "en", "https://a.example.com/farm",
                Instant.parse("2026-12-29T10:00:00Z"), null, NOW, List.of(NewsLink.company("DEMO", false)), "");
        ExternalNewsItem bySymbol = item("eins", "Demo warns", "https://a.example.com/x", "2026-12-29T09:00:00Z", "");
        MarketContext context = new MarketContext(() -> List.of(source("eins", "Quelle Eins", byName, bySymbol)), null, List.of(), null,
                null, Clock.fixed(NOW, ZoneOffset.UTC));
        DeskToolbox toolbox = new DeskToolbox();
        ContextTools.register(toolbox, context);

        String text = call(toolbox, "data_news", Map.of("symbol", "DEMO"));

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
                url -> new ArticleReader.Article(url, "Titel", "Text", "Hinweis"), sources, Clock.fixed(NOW, ZoneOffset.UTC));
        DeskToolbox toolbox = new DeskToolbox();
        ContextTools.register(toolbox, context);

        String text = call(toolbox, "data_rates", Map.of());
        assertTrue(text.contains("2026-12-28 | SOFR [SOFR] | 3.62 %") && text.contains("Bedingungen der Bank gelten."), text);
        assertTrue(call(toolbox, "data_filings", Map.of("symbol", "")).contains("US-Symbol"));
        assertTrue(call(toolbox, "data_filings", Map.of("symbol", "DEMO")).contains("keine Meldungen"));
        assertTrue(call(toolbox, "data_sources", Map.of()).contains("Bank [bank]: liefert | zuletzt: Zinssätze 1"),
                "asking for the rates told the register that the bank delivers: " + call(toolbox, "data_sources", Map.of()));
        assertTrue(call(toolbox, "data_article", Map.of("url", "https://a.example.com/x")).contains("Hinweis: Hinweis"));
        assertEquals("Keine Nachrichtenquelle eingeschaltet.", call(toolbox, "data_news", Map.of()));
    }
}
