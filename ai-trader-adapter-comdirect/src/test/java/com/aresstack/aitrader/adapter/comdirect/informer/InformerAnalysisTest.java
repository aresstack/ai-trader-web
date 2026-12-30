package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.adapter.comdirect.CustomerWebSession;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.InfoSection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The walk through the pages behind the login. Their real layout is unknown, so the pages here are
 * invented in several shapes: what counts is that ratings are found by their words, that everything
 * else is kept, and that nothing about the customer reaches a snapshot or the log.
 */
class InformerAnalysisTest {
    private static final CustomerWebSession SESSION = new CustomerWebSession(
            List.of(new CustomerWebSession.Cookie("sid", "secret", ".comdirect.de", "/", -1, true, true)), 0);
    private static final String ISIN = "DE0000000001";

    private final Logger logger = Logger.getLogger("com.aresstack.aitrader.adapter.comdirect.informer");
    private final List<String> log = new ArrayList<>();
    private final Handler listener = new Handler() {
        private final SimpleFormatter format = new SimpleFormatter();

        @Override public void publish(LogRecord record) {
            log.add(format.formatMessage(record));
        }

        @Override public void flush() {
        }

        @Override public void close() {
        }
    };

    @BeforeEach void listen() {
        logger.addHandler(listener);
    }

    @AfterEach void stop() {
        logger.removeHandler(listener);
    }

    private static FixtureBrowser customerArea() {
        return new FixtureBrowser(url -> {
            if (url.contains("/inf/aktien/" + ISIN)) return "customer:kunde-uebersicht.html";
            if (url.contains("analystenmeinungen.html?ID_NOTATION=163500")) return "customer:kunde-analysten.html";
            if (url.contains("einzelbewertungen.html")) return "customer:kunde-einzelbewertungen.html";
            if (url.contains("research/uebersicht.html")) return "customer:kunde-research.html";
            return null;
        }, Map.of());
    }

    private static AnalystOpinions read(FixtureBrowser browser) {
        return new InformerSecurityInfo(session -> browser, () -> Optional.of(SESSION)).collectAnalysts(ISIN);
    }

    @Test void followsTheLinksOfThePageAndJoinsWhatItFinds() {
        FixtureBrowser browser = customerArea();
        AnalystOpinions opinions = read(browser);
        assertEquals(DataAvailability.AVAILABLE, opinions.availability(), opinions.error());
        assertEquals("Beispiel SE", opinions.name());
        assertNull(opinions.error());

        AnalystConsensus provider = opinions.provider().orElseThrow();
        assertEquals(15, provider.buy(), "the column of today counts, and adding is buying");
        assertEquals(4, provider.hold());
        assertEquals(3, provider.sell(), "reducing is selling");
        assertEquals(22, provider.analystCount());
        assertEquals(new BigDecimal("262.40"), provider.averageTarget());
        assertEquals(new BigDecimal("310.00"), provider.highTarget(), "the target, not the high of the year");
        assertEquals(new BigDecimal("185.00"), provider.lowTarget());
        assertEquals("EUR", provider.currency());
        assertEquals(LocalDate.of(2026, 12, 18), provider.asOf());

        assertEquals(2, opinions.ratings().size(), "a credit rating is no advice on the share: " + opinions.ratings());
        AnalystRating first = opinions.ratings().get(0);
        assertEquals("Bank A", first.house(), "the house, not the person");
        assertEquals(LocalDate.of(2026, 12, 18), first.date());
        assertEquals(AnalystRating.Recommendation.BUY, first.recommendation());
        assertEquals(new BigDecimal("280.00"), first.targetPrice());
        assertEquals("EUR", first.currency(), "the currency stands in the column's head");
        assertEquals(AnalystRating.Recommendation.HOLD, opinions.ratings().get(1).recommendation());

        List<String> titles = opinions.sections().stream().map(InfoSection::title).toList();
        assertTrue(titles.contains("Empfehlungen im Zeitverlauf") || titles.contains("Analysten · Empfehlungen im Zeitverlauf"), titles.toString());
        assertTrue(titles.contains("Research · Gesamteindruck"), "a text about chance and risk is kept: " + titles);
        assertTrue(titles.stream().noneMatch(title -> title.contains("Hinweise")), "conditions of use are not: " + titles);
        assertTrue(opinions.sections().toString().contains("Die Analysten erwarten für das laufende Geschäftsjahr steigende Gewinne."),
                "a line break of the source does not cut a sentence");

        assertTrue(browser.visited.stream().noneMatch(url -> url.contains("ID_NOTATION=777")), "another share's page is not opened");
        assertTrue(browser.visited.stream().noneMatch(url -> url.contains("chart") || url.contains("jahresbilanz") || url.contains("order")),
                browser.visited.toString());
        assertTrue(opinions.sourceUrl().contains("analystenmeinungen.html") || opinions.sourceUrl().contains("einzelbewertungen.html"), opinions.sourceUrl());
    }

    @Test void nothingAboutTheCustomerLeavesThePage() {
        AnalystOpinions opinions = read(customerArea());
        String stored = opinions.toString();
        String logged = String.join("\n", log);
        for (String text : List.of(stored.replace(opinions.sourceUrl(), ""), logged)) {
            for (String personal : List.of("Mustermann", "Max", "12345678", "Zugangsnummer", "8.888", "111,11", "Einstandskurs", "Ihr Depot",
                    "Mein Depot", "Letzter Login", "geheim", "secret", "sid", "?")) {
                assertFalse(text.contains(personal), personal + " in: " + text);
            }
        }
    }

    @Test void theLogTellsWhatEveryPageLookedLike() {
        read(customerArea());
        String logged = String.join("\n", log);
        assertTrue(logged.contains("Verweise auf Analyseseiten: /inf/aktien/detail/analyse/analystenmeinungen.html „Analysten“"), logged);
        assertTrue(logged.contains("kunde.comdirect.de/inf/aktien/detail/analyse/analystenmeinungen.html: erkannt Urteil des Anbieters"), logged);
        assertTrue(logged.contains("[Einstufung | vor 3 Monaten | vor 1 Monat | aktuell] 6 Zeilen (Kaufen, Aufstocken, Halten, Reduzieren, Verkaufen, Anzahl Analysten)"), logged);
        assertTrue(logged.contains("einzelbewertungen.html: erkannt 2 einzelne Bewertungen"), logged);
        assertTrue(logged.contains("persönlichen Angaben ausgelassen"), logged);
        assertTrue(logged.contains("research/uebersicht.html: keine Bewertung erkannt"), logged);
    }

    @Test void readsASummaryWithoutAnyTable() {
        AnalystOpinions opinions = read(new FixtureBrowser(url -> url.contains("/inf/aktien/" + ISIN) ? "customer:overview.html"
                : url.contains("analystenbewertung.html") ? "customer:kunde-analysten-text.html" : null, Map.of()));
        AnalystConsensus provider = opinions.provider().orElseThrow();
        assertEquals(12, provider.buy());
        assertEquals(6, provider.hold());
        assertEquals(1, provider.sell());
        assertEquals(new BigDecimal("255.50"), provider.averageTarget());
        assertEquals(LocalDate.of(2026, 12, 18), provider.asOf());
        assertTrue(opinions.sections().toString().contains("19 Analysten, Stand 18.12.26"), "the text stays readable for the advisors");
    }

    @Test void theHintForCustomersIsNoAnswer() {
        AnalystOpinions opinions = read(new FixtureBrowser(url -> url.contains("/inf/aktien/" + ISIN) ? "overview.html"
                : url.contains("analystenbewertung.html") ? "nur-kunden.html" : null, Map.of()));
        assertEquals(DataAvailability.LOGIN_REQUIRED, opinions.availability(), "the page opened, but as for a visitor");
        assertTrue(opinions.sections().isEmpty());
        assertTrue(String.join("\n", log).contains("nur der Hinweis, dass dieser Teil Kunden vorbehalten ist"));
    }

    @Test void theCustomersHostIsTriedWhenThePublicOneAsksForALogin() {
        FixtureBrowser browser = new FixtureBrowser(url -> {
            if (url.contains("/inf/aktien/" + ISIN)) return "overview.html";
            if (url.startsWith("https://kunde.comdirect.de") && url.contains("analystenbewertung.html")) return "analysten.html";
            return "login:" + url;
        }, Map.of());
        AnalystOpinions opinions = read(browser);
        assertEquals(DataAvailability.AVAILABLE, opinions.availability(), opinions.error());
        assertEquals(3, opinions.ratings().size());
        assertEquals(12, opinions.provider().orElseThrow().buy());
        assertEquals(1, opinions.provider().orElseThrow().sell(), "selling is not read as buying");
    }

    @Test void aPageWithoutRatingsIsKeptWordForWord() {
        AnalystOpinions opinions = read(new FixtureBrowser(url -> url.contains("/inf/aktien/" + ISIN) ? "customer:overview.html"
                : url.contains("analystenbewertung.html") ? "customer:kunde-research.html" : null, Map.of()));
        assertEquals(DataAvailability.AVAILABLE, opinions.availability());
        assertTrue(opinions.ratings().isEmpty());
        assertTrue(opinions.provider().isEmpty());
        assertTrue(opinions.error().contains("keine Bewertung darin erkannt"), opinions.error());
        assertTrue(opinions.sections().toString().contains("4 von 4 Sternen"));
    }

    @Test void greetingsNameTheCustomerOnlyOnce() {
        var page = InformerPage.of("https://kunde.comdirect.de/inf/aktien/x", """
                <body><div>Willkommen zurück, Erika Musterfrau!</div><main><h1>Beispiel SE Aktie</h1>
                <h2>Analyse</h2><p>Der Konsens der Analysten lautet Halten, das mittlere Kursziel liegt über dem Kurs.</p>
                <p>Erika, 3 neue Nachrichten</p><p>Konto 1234567890</p>
                <p>Die Marktkapitalisierung beträgt 211.530.000.000 EUR, die ISIN ist DE0007164600.</p>
                <p>Ein längerer Satz, damit der Hauptteil lang genug ist und als solcher erkannt wird, auch ohne weitere Inhalte.</p></main></body>
                """, List.of());
        String text = page.texts().toString();
        assertFalse(text.contains("Erika"), text);
        assertFalse(text.contains("1234567890"), text);
        assertTrue(text.contains("211.530.000.000"), "market figures are no account numbers: " + text);
        assertTrue(text.contains("DE0007164600"), text);
        assertEquals(2, page.personal());
    }

    @Test void embeddedFramesAreReadAsPartOfThePage() {
        var page = InformerPage.of("https://kunde.comdirect.de/inf/aktien/x", "<body><h1>Beispiel SE Aktie</h1></body>",
                List.of(new BrowserBridge.Frame("https://research.example/share?user=1", FixtureBrowser.load("kunde-research.html"))));
        assertEquals(List.of("research.example/share"), page.frames(), "place only, no parameters");
        assertTrue(page.texts().toString().contains("4 von 4 Sternen"));
    }
}
