package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.adapter.comdirect.CustomerWebSession;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.OtherCall;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What stands behind a single call: the report, how often its house was right, and the comparison of all houses. The
 * pages have the shape of the provider's, their contents are invented.
 */
class InformerReportsTest {
    private static final String ISIN = "DE0000000001";
    private static final String BASE = "https://www.comdirect.de/inf/aktien/detail/analyse/";
    private static final AnalystRating CALL = rating("UBS senkt Beispiel auf 'Neutral' - Ziel 19 Euro", LocalDate.of(2026, 12, 14), LocalTime.of(9, 51),
            BASE + "analystenbewertung.html?ISIN=DE0000000001&ID_ANALYSE=9000001");

    private final Logger logger = Logger.getLogger("com.aresstack.aitrader.adapter.comdirect.informer");
    private final List<String> log = new ArrayList<>();
    private final List<FixtureBrowser> browsers = new ArrayList<>();
    private CustomerWebSession session = session("secret");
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

    private static CustomerWebSession session(String value) {
        return new CustomerWebSession(List.of(new CustomerWebSession.Cookie("sid", value, ".comdirect.de", "/", -1, true, true)), 0);
    }

    private static AnalystRating rating(String title, LocalDate date, LocalTime time, String link) {
        return com.aresstack.aitrader.application.company.AnalystWords.rating(title, "UBS", date, time, link);
    }

    private InformerSecurityInfo reader(Function<String, String> pages) {
        return new InformerSecurityInfo(login -> {
            FixtureBrowser browser = new FixtureBrowser(pages, Map.of());
            browsers.add(browser);
            return browser;
        }, () -> Optional.ofNullable(session));
    }

    private static String customerArea(String url) {
        if (url.contains("ID_ANALYSE=9000001")) return "customer:kunde-meldung.html";
        if (url.contains("analystenvergleich.html")) return "customer:kunde-vergleich.html";
        if (url.contains("/inf/hilfe/")) return "customer:kunde-hilfe.html";
        return url.contains("analystenbewertung.html?ISIN=" + ISIN) ? "customer:kunde-analysten-liste.html" : null;
    }

    private List<String> visited() {
        return browsers.stream().flatMap(browser -> browser.visited.stream()).toList();
    }

    @Test void theReportSaysWhyAndHowOftenTheHouseWasRight() {
        AnalystReport report = reader(InformerReportsTest::customerArea).collectReport(ISIN, CALL);
        assertTrue(report.of(CALL));
        assertTrue(report.text().startsWith("Die Großbank UBS hat Beispiel von \"Buy\" auf \"Neutral\" abgestuft"), report.text());
        assertTrue(report.text().contains("Herr Muster vom Vorstand"), "a report may name people");
        assertTrue(report.text().endsWith("wie erwartet eingetroffen."), "without the writers' marks: " + report.text());
        assertTrue(report.disclosure().startsWith("Veröffentlichung der Original-Studie: 14.12.2026"), report.disclosure());
        assertFalse(report.disclosure().contains("Auswahl Analyse"), report.disclosure());
        assertEquals("UBS Investment Bank", report.source());
        assertEquals(LocalDate.of(2026, 12, 14), report.date());
        assertEquals(LocalTime.of(9, 51), report.time());

        HouseRecord house = report.house();
        assertEquals("UBS", house.name());
        assertEquals(40, house.forecasts());
        assertEquals(new BigDecimal("62.50"), house.hitRate());
        assertEquals(3, house.others().size(), "neither the buttons nor the counts are calls: " + house.others());
        OtherCall first = house.others().get(0);
        assertEquals(LocalDate.of(2026, 12, 22), first.date());
        assertEquals("Muster", first.share());
        assertEquals("DE0000000002", first.code());
        assertEquals(Recommendation.BUY, first.recommendation());
        assertEquals(new BigDecimal("40"), first.target(), "the whole title stands behind the cut one");
        assertEquals(Recommendation.SELL, house.others().get(1).recommendation());
        assertEquals("", house.others().get(1).code());
        assertEquals("Test", house.others().get(2).share());
        assertTrue(house.others().stream().noneMatch(other -> other.link().contains("geheim")), house.others().toString());
        assertEquals(1, visited().size(), "one call, one page: " + visited());
    }

    @Test void theLogSaysWhatWasFoundButNothingOfTheReport() {
        reader(InformerReportsTest::customerArea).collectReport(ISIN, CALL);
        String logged = String.join("\n", log);
        assertTrue(logged.contains("Bericht kunde.comdirect.de/inf/aktien/detail/analyse/analystenbewertung.html: Schlagzeile gefunden, mit Zeitpunkt, Text "), logged);
        assertTrue(logged.contains("40 Prognosen, 62,50 % eingetroffen, 3 weitere Analysen"), logged);
        assertTrue(logged.contains("Vergleich der Häuser: kunde.comdirect.de/inf/aktien/detail/analyse/analystenvergleich.html (Parameter ID_NOTATION, 1 weitere)"), logged);
        assertTrue(logged.contains("Hilfe: kunde.comdirect.de/inf/hilfe/analystenbewertung.html"), logged);
        assertTrue(logged.contains("Erklärung der Quote: nicht gefunden"), "no promise is no explanation: " + logged);
        for (String word : List.of("Großbank", "bewertet", "Offenlegung", "geheim", "secret", "SID", "9000001")) assertFalse(logged.contains(word), word + " in: " + logged);
    }

    @Test void aPageBuiltInAnotherWayIsReadByItsWords() {
        String page = """
                <body><a>Abmelden</a><h1>Beispiel SE Aktie</h1><table><tr><td>
                <h3>UBS senkt Beispiel auf 'Neutral' - Ziel 19 Euro</h3><p>14.12.26 09:51 Uhr</p>
                <p>Die Großbank UBS hat das Kursziel für Beispiel von 18 auf 19 Euro angehoben, das steht in einer erfundenen Studie vom Montag.</p>
                <p>Ein zweiter Absatz nennt weitere erfundene Gründe und ist ebenfalls lang genug, um als Satz erkannt zu werden.</p>
                <p>Quelle:</p><p>UBS</p><p>Dieser Satz steht hinter der Quelle, ist ebenso lang und gehört deshalb nicht mehr zum Bericht der Bank.</p></td><td>
                <p>Anzahl Prognosen: 12</p><p>Trefferquote 50,0 %</p></td></tr></table></body>
                """;
        ReportPage read = new ReportPage(InformerPage.of("https://kunde.comdirect.de/inf/x", page, List.of()), CALL, java.time.Instant.EPOCH);
        assertTrue(read.useful());
        AnalystReport report = read.report(java.time.Instant.EPOCH);
        assertTrue(report.text().startsWith("Die Großbank UBS") && report.text().contains("Ein zweiter Absatz"), report.text());
        assertFalse(report.text().contains("hinter der Quelle"), report.text());
        assertEquals("UBS", report.source());
        assertEquals(12, report.house().forecasts());
        assertEquals(new BigDecimal("50.0"), report.house().hitRate());
        assertEquals(LocalTime.of(9, 51), report.time(), "without a head the call itself knows its day");
    }

    @Test void theSameHeadlineOfAnotherDayIsAnotherCall() {
        AnalystRating earlier = rating(CALL.note(), LocalDate.of(2026, 11, 2), LocalTime.of(7, 0), CALL.link());
        AnalystReport report = reader(InformerReportsTest::customerArea).collectReport(ISIN, earlier);
        assertEquals("", report.text(), "the reason on the page belongs to another day");
        assertEquals(new BigDecimal("62.50"), report.house().hitRate(), "but the house is the same");
        assertTrue(String.join("\n", log).contains("Schlagzeile nicht gefunden"), log.toString());
    }

    @Test void aPageAboutAnotherCallTellsNothing() {
        AnalystRating other = com.aresstack.aitrader.application.company.AnalystWords.rating("Barclays belässt Beispiel auf 'Underweight' - Ziel 15 Euro", "BARCLAYS",
                LocalDate.of(2026, 11, 12), LocalTime.of(10, 5), CALL.link());
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> reader(InformerReportsTest::customerArea).collectReport(ISIN, other));
        assertTrue(failure.getMessage().contains("steht im Protokoll"), failure.getMessage());
        String logged = String.join("\n", log);
        assertTrue(logged.contains("Bericht nicht erkannt"), logged);
        assertFalse(logged.contains("Großbank"), logged);
    }

    @Test void anAddressThatEndedWithItsLoginIsLookedUpInTheList() {
        AnalystRating old = rating(CALL.note(), CALL.date(), CALL.time(), BASE + "analystenbewertung.html?ID_ANALYSE=1");
        AnalystReport report = reader(InformerReportsTest::customerArea).collectReport(ISIN, old);
        assertTrue(report.text().startsWith("Die Großbank UBS"));
        assertEquals(3, visited().size(), visited().toString());
        assertTrue(visited().getLast().contains("ID_ANALYSE=9000001"), "as the list has it: " + visited().getLast());
        assertTrue(String.join("\n", log).contains("Bericht über die Liste"), log.toString());
    }

    @Test void theAddressOfTheListIsOpenedAsThisLoginGaveIt() {
        InformerSecurityInfo reader = reader(InformerReportsTest::customerArea);
        AnalystRating read = reader.collectAnalysts(ISIN).ratings().get(0);
        assertFalse(read.link().contains("SID"), "nothing of the login is kept: " + read.link());
        reader.collectReport(ISIN, read);
        assertTrue(visited().getLast().contains("SID=geheim"), visited().getLast());
    }

    @Test void withoutALoginNothingIsOpened() {
        session = null;
        SourceTrouble trouble = assertThrows(SourceTrouble.class, () -> reader(InformerReportsTest::customerArea).collectReport(ISIN, CALL));
        assertEquals(SourceNeed.Kind.LOGIN, trouble.help());
        assertFalse(trouble.asked());
        assertTrue(browsers.isEmpty());
    }

    @Test void aLoginThatEndedIsSaid() {
        InformerSecurityInfo reader = reader(url -> "login:" + url);
        for (Runnable question : List.<Runnable>of(() -> reader.collectReport(ISIN, CALL), () -> reader.compareHouses(ISIN, CALL))) {
            SourceTrouble trouble = assertThrows(SourceTrouble.class, question::run);
            assertEquals(SourceNeed.Kind.LOGIN, trouble.help());
            assertTrue(trouble.asked());
        }
        assertTrue(String.join("\n", log).contains("Anmeldung nicht angenommen"), log.toString());
    }

    @Test void aCallWithoutAnAddressHasNoReport() {
        AnalystRating bare = rating(CALL.note(), CALL.date(), CALL.time(), "");
        assertThrows(NotCovered.class, () -> reader(InformerReportsTest::customerArea).collectReport(ISIN, bare));
    }

    // ── All houses ─────────────────────────────────────────────

    @Test void onePageComparesAllHouses() {
        InformerSecurityInfo reader = reader(InformerReportsTest::customerArea);
        reader.collectReport(ISIN, CALL);
        HouseComparison comparison = reader.compareHouses(ISIN, CALL);
        assertEquals(List.of("Jefferies", "UBS", "Muster Research"), comparison.houses().stream().map(HouseRecord::name).toList(), "a house without a rate is not known");
        assertEquals(1120, comparison.houses().get(0).forecasts());
        assertEquals(new BigDecimal("71.30"), comparison.houses().get(0).hitRate());
        assertTrue(comparison.explanation().startsWith("Eine Prognose gilt als eingetroffen, wenn die Aktie das Kursziel innerhalb"), comparison.explanation());
        assertTrue(comparison.explanation().endsWith("bezieht sich auf alle Prognosen des Hauses."), comparison.explanation());
        assertEquals(3, visited().size(), "the call, the comparison and the help: " + visited());
        assertEquals(1, browsers.size(), "one browser for all of them");
        assertTrue(reader.pause().compareTo(Duration.ofSeconds(3)) >= 0, "the provider is left in peace");
        String logged = String.join("\n", log);
        assertTrue(logged.contains("3 Häuser mit Trefferquote"), logged);
        assertTrue(logged.contains("comdirect erklärt die Trefferquote so: „Eine Prognose gilt"), logged);
        assertTrue(logged.contains("[Analyst | Anzahl Prognosen | bereits eingetroffene Progn.] 4 Zeilen"), logged);
        assertFalse(logged.contains("Mustermann"), logged);
    }

    @Test void theComparisonFindsItsWayWithoutAReportBefore() {
        HouseComparison comparison = reader(InformerReportsTest::customerArea).compareHouses(ISIN, CALL);
        assertEquals(3, comparison.houses().size());
    }

    @Test void aComparisonThatCountsSomethingElseIsNotUsed() {
        List<HouseRecord> houses = HousesPage.houses(InformerPage.of("https://kunde.comdirect.de/inf/x", FixtureBrowser.load("kunde-vergleich.html"), List.of()), java.time.Instant.EPOCH);
        assertTrue(HousesPage.agrees(houses, new HouseRecord("UBS", 40, new BigDecimal("62.5"), List.of(), java.time.Instant.EPOCH)));
        assertTrue(HousesPage.agrees(houses, new HouseRecord("Demo Bank", 40, new BigDecimal("1"), List.of(), java.time.Instant.EPOCH)), "a house it does not list proves nothing");
        assertFalse(HousesPage.agrees(houses, new HouseRecord("UBS", 40, new BigDecimal("33.3"), List.of(), java.time.Instant.EPOCH)));
        assertFalse(HousesPage.agrees(houses, new HouseRecord("UBS", 4000, new BigDecimal("62.5"), List.of(), java.time.Instant.EPOCH)));
    }

    @Test void aTableWithoutHeadsIsReadWhenItLeavesNoDoubt() {
        String one = "<body><h1>Vergleich</h1><table><tr><td>UBS</td><td>12</td><td>50,0 %</td></tr><tr><td>Barclays</td><td>8</td><td>25,0 %</td></tr></table></body>";
        String two = "<body><h1>Vergleich</h1><table><tr><td>UBS</td><td>12,1 %</td><td>50,0 %</td></tr><tr><td>Barclays</td><td>8,5 %</td><td>25,0 %</td></tr></table></body>";
        assertEquals(List.of("UBS", "Barclays"), HousesPage.houses(InformerPage.of("https://kunde.comdirect.de/inf/x", one, List.of()), java.time.Instant.EPOCH).stream()
                .map(HouseRecord::name).toList());
        assertTrue(HousesPage.houses(InformerPage.of("https://kunde.comdirect.de/inf/x", two, List.of()), java.time.Instant.EPOCH).isEmpty(), "which one is the rate?");
    }

    @Test void theExplanationMayHideInAnIcon() {
        InformerPage page = InformerPage.of("https://kunde.comdirect.de/inf/x", """
                <body><h1>x</h1><span class="info" data-content="&lt;p&gt;Die Trefferquote zählt den Anteil der Prognosen, deren Kursziel erreicht wurde.&lt;/p&gt;">i</span>
                <p>Die Prognosen der Analysten müssen nicht eintreffen, wenn sich das Umfeld ändert, eine Gewähr gibt es nicht.</p></body>
                """, List.of());
        assertEquals("Die Trefferquote zählt den Anteil der Prognosen, deren Kursziel erreicht wurde.", Explanation.of(page, ""));
        assertEquals("", Explanation.of(page, "Die Trefferquote zählt den Anteil der Prognosen, deren Kursziel erreicht wurde."), "what a report says explains nothing");
    }

    @Test void aNewLoginGetsABrowserOfItsOwn() {
        InformerSecurityInfo reader = reader(InformerReportsTest::customerArea);
        reader.collectReport(ISIN, CALL);
        reader.collectReport(ISIN, CALL);
        assertEquals(1, browsers.size());
        session = session("other");
        reader.collectReport(ISIN, CALL);
        assertEquals(2, browsers.size());
        reader.close();
    }
}
