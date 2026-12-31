package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.analysts.RatingLimits;
import com.aresstack.aitrader.application.analysts.RatingWeight;
import com.aresstack.aitrader.application.context.CompanyFactsPort;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.OtherCall;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.Trend;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class CompanyToolsTest {
    private static final String ISIN = "US0000000010";
    /** One euro is 1.25 dollars. */
    private static final CurrencyRates RATES = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB",
            List.of(LocalDate.of(2026, 12, 28)), Map.of("USD", new double[]{1.25}))),
            Clock.fixed(Instant.parse("2026-12-29T10:00:00Z"), ZoneId.of("Europe/Berlin")), Runnable::run);
    private final ExecutorService worker = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task);
        thread.setDaemon(true);
        return thread;
    });
    private final Kept store = new Kept();
    private final RatingWeight weight = new RatingWeight(RatingLimits.USUAL);
    private volatile Function<AnalystRating, AnalystReport> report = call -> { throw new IllegalStateException("nicht gefragt"); };

    @Test void theFiguresComeWithSourceDateAndTheWayToTodaysRatios() throws Exception {
        String text = call(tools(isin -> filled(), isin -> locked(null)), "data_company", Map.of("security", "Demo Chips"));
        assertTrue(text.startsWith("Demo Chips Corp. (ISIN US0000000010, US-Symbol DEMO)"), text);
        assertTrue(text.contains("Quelle: SEC EDGAR und Comdirect Informer, gelesen "), text);
        assertTrue(text.contains("Hinweis: Der Bericht 10-Q fehlt noch"), text);
        assertTrue(text.contains("Kennzahl | 2027e | 2026 | 2025"), text);
        assertTrue(text.contains("Umsatz (USD) | 80,00 Mrd. | 52,00 Mrd. | 40,00 Mrd."), text);
        assertTrue(text.contains("Kennzahl | Q1 2027"), text);
        assertTrue(text.contains("Letzte 12 Monate: Umsatz 59,00 Mrd. USD; Ergebnis je Aktie 1,50 USD"), text);
        assertTrue(text.contains("KGV = Kurs ÷ 1,50 (Ergebnis je Aktie, letzte 12 Monate)"), text);
        assertTrue(text.contains("KBV = Kurs ÷ 3,00 (Eigenkapital je Aktie, berechnet)"), text);
        assertTrue(text.contains("KUV = Kurs ÷ 5,90 (Umsatz je Aktie, letzte 12 Monate, berechnet)"), text);
        assertTrue(text.contains("in USD stehen muss"), text);
        assertTrue(text.contains("Herkunft: Comdirect Informer: 2027e; SEC EDGAR, 10-K vom 25.02.2026: 2026, 2025; SEC EDGAR, 10-Q vom 20.05.2026: Q1 2027; "), text);
        assertTrue(text.contains("Dividenden: 2026: 0,40 USD"), text);
        assertTrue(text.contains("Bilanzprognose: zeigt comdirect nur nach der Anmeldung."), text);
        assertTrue(text.contains("Nächster Zahlentermin (Schätzer, abgefragt "), text);
        assertFalse(text.contains("Empfehlungen"), "the analysts have a tool of their own");
        assertEquals(text, call(tools(isin -> { throw new AssertionError("stored and fresh"); }, null), "data_company", Map.of("symbol", "DEMO")));
    }

    @Test void whatIsMissingIsSaidWithTheReason() throws Exception {
        DeskToolbox failing = tools(isin -> new SecurityFundamentals(isin, "", "", Instant.now(), "Seite", "", DataAvailability.ERROR, false,
                CompanyProfile.empty(), List.of(), List.of(), "Die Seite antwortet nicht."), isin -> locked(null));
        assertTrue(call(failing, "data_company", Map.of("security", ISIN)).contains("Keine Geschäftszahlen, weil: Die Seite antwortet nicht."));
        assertTrue(call(failing, "data_analysts", Map.of("security", ISIN)).contains("Der Nutzer ist gerade nicht angemeldet."));
        assertTrue(call(failing, "data_company", Map.of("security", "Gibtesnicht")).startsWith("Kein Wertpapier „Gibtesnicht“ gefunden."));
        assertTrue(call(failing, "data_company", Map.of("security", "Demo")).startsWith("„Demo“ passt auf mehrere Wertpapiere"));
        assertEquals("Nenne die Aktie: Name, ISIN, WKN oder US-Symbol.", call(failing, "data_company", Map.of()));
    }

    @Test void anIndexHasNoFiguresAndThatIsNobodysFault() throws Exception {
        DeskToolbox toolbox = tools(isin -> { throw new AssertionError("nothing to read"); }, null);
        String words = "„DAX“ steht für DAX Performance-Index (Index, ISIN DE0008469008). Geschäftszahlen und Analystenbewertungen gibt es nur zu Aktien; hier fehlt also nichts.";
        assertEquals(words, call(toolbox, "data_company", Map.of("security", "DAX")));
        assertEquals(words, call(toolbox, "data_analysts", Map.of("security", "DAX")));
    }

    @Test void figuresOfYearsAgoAreMarkedAsOld() throws Exception {
        assertFalse(call(tools(isin -> until(LocalDate.now().minusMonths(17)), null), "data_company", Map.of("security", ISIN)).contains("Achtung"));
        store.fundamentals.clear();
        LocalDate last = LocalDate.now().minusYears(6);
        String text = call(tools(isin -> until(last), null), "data_company", Map.of("security", ISIN));
        assertTrue(text.contains("Achtung: Die neuesten Zahlen reichen nur bis " + DateTimeFormatter.ofPattern("dd.MM.yyyy").format(last) + "."), text);
    }

    private static SecurityFundamentals until(LocalDate last) {
        String origin = "SEC EDGAR, 10-K vom " + DateTimeFormatter.ofPattern("dd.MM.yyyy").format(last.plusDays(40)) + ", Geschäftsjahr bis " + DateTimeFormatter.ofPattern("dd.MM.yyyy").format(last);
        return new SecurityFundamentals(ISIN, "", "Demo Chips Corp.", Instant.now(), "SEC EDGAR", "", DataAvailability.AVAILABLE, false, CompanyProfile.empty(),
                List.of(new FundamentalFigure("Umsatz", String.valueOf(last.getYear()), new BigDecimal("40"), "Mrd. USD", FundamentalFigure.Kind.HISTORICAL, "40,00 Mrd.", origin)), List.of(), null);
    }

    @Test void aSlowSourceDoesNotHoldTheTalkUp() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CompanyTools tools = build(isin -> {
            await(release);
            return filled();
        }, isin -> locked(null)).waiting(Duration.ofMillis(80), Duration.ofMillis(80));
        String first = tools.company(ISIN, 5);
        assertTrue(first.contains("Keine Geschäftszahlen, weil: wird noch gelesen"), first);
        release.countDown();
        for (int wait = 0; wait < 100 && store.fundamentals.isEmpty(); wait++) Thread.sleep(20);
        assertTrue(tools.company(ISIN, 5).contains("Umsatz (USD)"), "what arrived later is there with the next question");
    }

    @Test void theRatingsNameHousesTargetsAndDays() throws Exception {
        AnalystOpinions rated = new AnalystOpinions(ISIN, "Demo Chips", Instant.now(), "Comdirect Informer", "", DataAvailability.AVAILABLE, true,
                new AnalystConsensus(30, 5, 1, 36, new BigDecimal("210.5"), new BigDecimal("300"), new BigDecimal("120"), "USD", LocalDate.of(2026, 12, 28), false),
                List.of(new AnalystRating("Demo Bank", LocalDate.of(2026, 12, 20), AnalystRating.Recommendation.BUY, "Kaufen", null, new BigDecimal("250"), "USD", "")), null);
        String text = call(tools(isin -> filled(), isin -> rated), "data_analysts", Map.of("security", ISIN));
        assertTrue(text.contains("Urteil laut Quelle: 30 kaufen, 5 halten, 1 verkaufen; Kursziel im Mittel 210,50 USD; Spanne 120,00 bis 300,00 USD; 36 Analysten; Stand 28.12.2026"), text);
        assertTrue(text.contains("20.12.2026 | Demo Bank | Kaufen | 250,00 USD"), text);
        assertTrue(text.contains("Empfehlungen der Analysten (Schätzer"), "the course over the months stands next to the broker's ratings: " + text);
    }

    @Test void theAverageTargetCountsEveryHouseWhateverItsCurrency() throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 20);
        AnalystOpinions rated = new AnalystOpinions(ISIN, "Demo Chips", Instant.now(), "Comdirect Informer", "", DataAvailability.AVAILABLE, true, null,
                List.of(new AnalystRating("Demo Bank", day, AnalystRating.Recommendation.BUY, "Kaufen", null, new BigDecimal("250"), "USD", ""),
                        new AnalystRating("Demo Haus", day, AnalystRating.Recommendation.BUY, "Kaufen", null, new BigDecimal("230"), "USD", ""),
                        new AnalystRating("Demo Research", day, AnalystRating.Recommendation.BUY, "Kaufen", null, new BigDecimal("240"), "EUR", "")), null);
        String text = call(tools(isin -> filled(), isin -> rated), "data_analysts", Map.of("security", ISIN));
        assertTrue(text.contains("Kursziel im Mittel 260,00 USD; Spanne 230,00 bis 300,00 USD; 3 Analysten"), text);
    }

    @Test void everyCallSaysWhichWayItWent() throws Exception {
        LocalDate day = LocalDate.now().minusDays(5);
        AnalystOpinions rated = new AnalystOpinions(ISIN, "Demo Chips", Instant.now(), "Comdirect Informer", "", DataAvailability.AVAILABLE, true, null,
                List.of(new AnalystRating("Demo Bank", day, null, "Neutral", AnalystRating.Recommendation.BUY, new BigDecimal("190"), "USD", "Demo Bank senkt Demo Chips auf 'Neutral'",
                                null, new BigDecimal("210"), null, LocalTime.of(9, 51), ""),
                        new AnalystRating("Demo Haus", day, null, "Buy", null, new BigDecimal("250"), "USD", "Demo Haus hebt Ziel", Trend.SAME, null, Trend.UP, null, ""),
                        new AnalystRating("Demo Research", day.minusYears(1), null, "", null, null, "", "Demo Research setzt Demo Chips auf die Liste")),
                List.of(new InfoSection("Rahmen", List.of(), List.of(List.of("Navigation")))), null);
        String text = call(tools(isin -> filled(), isin -> rated), "data_analysts", Map.of("security", ISIN));
        assertTrue(text.contains(" 09:51 | Demo Bank | Neutral (Halten), herabgestuft von Kaufen | 190,00 USD, gesenkt von 210,00\n"), text);
        assertTrue(text.contains(" | Demo Haus | Buy (Kaufen), belassen | 250,00 USD, angehoben\n"), text);
        assertTrue(text.contains(" | Demo Research | – | – | Demo Research setzt Demo Chips auf die Liste"), text);
        assertTrue(text.contains("In den letzten 3 Monaten (2 Bewertungen): 1 mal herabgestuft, 1 mal Kursziel angehoben, 1 mal Kursziel gesenkt"), text);
        assertFalse(text.contains("Navigation"), text);
        assertFalse(text.contains("Trefferquote"), "nobody has read about these houses, and without a login nobody will: " + text);
    }

    @Test void aHouseSaysHowOftenItWasRightAndWhyItSaysSo() throws Exception {
        LocalDate day = LocalDate.now().minusDays(5);
        AnalystOpinions rated = new AnalystOpinions(ISIN, "Demo Chips", Instant.now(), "Comdirect Informer", "", DataAvailability.AVAILABLE, true, null,
                List.of(new AnalystRating("Demo Bank", day, null, "Kaufen", null, new BigDecimal("250"), "USD", "Demo Bank hebt Demo Chips", null, null, null, null, "https://example.test/1"),
                        new AnalystRating("Demo Haus", day.minusDays(9), null, "Halten", null, new BigDecimal("190"), "USD", "Demo Haus senkt Demo Chips", null, null, null, null, "https://example.test/2"),
                        new AnalystRating("Demo Bank", day.minusDays(30), null, "Halten", null, new BigDecimal("200"), "USD", "Demo Bank belässt Demo Chips", null, null, null, null, "https://example.test/3")), null);
        store.houses = new HouseComparison(List.of(new HouseRecord("Demo Bank", 99, new BigDecimal("51.51"), List.of(), Instant.now()), new HouseRecord("Demo Haus", 12, new BigDecimal("66.7"),
                List.of(new OtherCall(day, "Muster", "DE0000000002", AnalystRating.Recommendation.SELL, new BigDecimal("12"), "EUR", "Demo Haus senkt Muster", ""),
                        new OtherCall(null, "", "", null, null, "", "Demo Haus sagt etwas", "")), Instant.now())), "");
        DeskToolbox tools = tools(isin -> filled(), isin -> rated);
        String text = call(tools, "data_analysts", Map.of("security", ISIN));
        assertTrue(text.contains("Einzelne Bewertungen, die neueste zuerst"), text);
        int newest = text.indexOf(" | Demo Bank (51,51 % von 99 Prognosen eingetroffen) | Kaufen");
        assertTrue(newest > 0 && newest < text.indexOf(" | Demo Haus (66,70 % von 12 Prognosen eingetroffen) | Halten"), "the day decides, not the rate: " + text);
        assertTrue(text.contains("sag das, statt es zu vermuten"), "nobody invents what the rate counts: " + text);

        String best = call(tools, "data_analysts", Map.of("security", ISIN, "best_houses", true));
        assertTrue(best.contains("Je Haus seine neueste Bewertung, das Haus mit der besten Trefferquote zuerst"), best);
        assertTrue(best.indexOf(" | Demo Haus (66,70 %") < best.indexOf(" | Demo Bank (51,51 %"), best);
        assertFalse(best.contains("200,00 USD"), "every house once: " + best);

        report = call -> new AnalystReport(call.note(), "Die Nachfrage lässt nach.", "Rechtliches", "DEMO HAUS AG", call.date(), null, null, Instant.now());
        String reason = call(tools, "data_analysts", Map.of("security", ISIN, "house", "demo haus"));
        assertTrue(reason.contains("Begründung (Quelle: DEMO HAUS AG): Die Nachfrage lässt nach."), reason);
        assertTrue(reason.contains("Demo Haus: 66,70 % von 12 Prognosen eingetroffen."), reason);
        assertTrue(reason.contains(" | Muster (DE0000000002) | Verkaufen | 12,00 EUR\n  – | Demo Haus sagt etwas | –"), reason);
        assertFalse(reason.contains("Rechtliches") || reason.contains("Demo Bank"), reason);
        report = call -> new AnalystReport(call.note(), "", "", "", call.date(), null, new HouseRecord("Demo Bank", 99, new BigDecimal("51.51"), List.of(), Instant.now()), Instant.now());
        String silent = call(tools, "data_analysts", Map.of("security", ISIN, "house", "Demo Bank"));
        assertTrue(silent.contains("Keine Begründung: Auf der Seite stand kein Text") && silent.contains("Demo Bank: 51,51 %"), silent);
        report = call -> { throw new IllegalStateException("Dafür musst du bei comdirect angemeldet sein."); };
        assertTrue(call(tools, "data_analysts", Map.of("security", ISIN, "house", "Demo Bank")).contains("Keine Begründung: Dafür musst du bei comdirect angemeldet sein."));
        assertTrue(call(tools, "data_analysts", Map.of("security", ISIN, "house", "Fremd")).contains("„Fremd“ steht nicht in der Liste. Bewertet haben die Aktie: Demo Bank, Demo Haus"));
    }

    @Test void anOldCallAndAHouseHardlyCountedComeWithTheReasonByTheUsersLimits() throws Exception {
        LocalDate day = LocalDate.now().minusDays(5);
        AnalystOpinions rated = new AnalystOpinions(ISIN, "Demo Chips", Instant.now(), "Comdirect Informer", "", DataAvailability.AVAILABLE, true, null,
                List.of(new AnalystRating("Demo Haus", day.minusMonths(8), AnalystRating.Recommendation.HOLD, "Halten", null, new BigDecimal("190"), "USD", ""),
                        new AnalystRating("Demo Bank", day, AnalystRating.Recommendation.BUY, "Kaufen", null, new BigDecimal("250"), "USD", ""),
                        new AnalystRating("Demo Research", day.minusDays(1), AnalystRating.Recommendation.BUY, "Kaufen", null, new BigDecimal("260"), "USD", "")), null);
        store.houses = new HouseComparison(List.of(new HouseRecord("Demo Bank", 99, new BigDecimal("51.51"), List.of(), Instant.now()),
                new HouseRecord("Demo Haus", 4, new BigDecimal("75"), List.of(), Instant.now())), "");
        report = call -> new AnalystReport(call.note(), "Die Nachfrage lässt nach.", "", "DEMO HAUS AG", call.date(), null, null, Instant.now());
        DeskToolbox tools = tools(isin -> filled(), isin -> rated);
        String text = call(tools, "data_analysts", Map.of("security", ISIN));
        assertTrue(text.contains("Demo Haus (75,00 % von 4 Prognosen eingetroffen) | Halten | 190,00 USD | Vorsicht: älter als 6 Monate; von diesem Haus sind erst 4 Prognosen gezählt\n"), text);
        assertTrue(text.contains("| Kaufen | 250,00 USD\n") && text.contains(" | Demo Research | Kaufen | 260,00 USD\n"), "nothing speaks against the others: " + text);
        assertTrue(text.contains("„Vorsicht“ folgt den Grenzen des Nutzers"), text);
        assertTrue(call(tools, "data_analysts", Map.of("security", ISIN, "house", "Demo Haus")).contains("\nVorsicht: älter als 6 Monate; von diesem Haus sind erst 4 Prognosen gezählt\n"));

        weight.change(new RatingLimits(12, 0));
        assertFalse(call(tools, "data_analysts", Map.of("security", ISIN)).contains("Vorsicht"), "the user's limits count from the next question on");
    }

    // ── Helpers ────────────────────────────────────────────────

    private static SecurityFundamentals filled() {
        String annual = "SEC EDGAR, 10-K vom 25.02.2026, Geschäftsjahr bis 25.01.2026";
        String quarter = "SEC EDGAR, 10-Q vom 20.05.2026, Quartal bis 26.04.2026";
        return new SecurityFundamentals(ISIN, "", "Demo Chips Corp.", Instant.now(), "SEC EDGAR und Comdirect Informer", "", DataAvailability.AVAILABLE, false,
                new CompanyProfile("Demo Chips Corp.", "Stellt Chips her.", "", "Halbleiter", "", Map.of("Symbol (USA)", "DEMO")),
                List.of(figure("Umsatz", "2026", "52", "Mrd. USD", Kind.HISTORICAL, "52,00 Mrd.", annual),
                        figure("Umsatz", "2025", "40", "Mrd. USD", Kind.HISTORICAL, "40,00 Mrd.", annual),
                        figure("Umsatz", "Q1 2027", "17", "Mrd. USD", Kind.HISTORICAL, "17,00 Mrd.", quarter),
                        figure("Umsatz", "letzte 12 Monate", "59", "Mrd. USD", Kind.CURRENT, "59,00 Mrd.", "SEC EDGAR, Summe der vier Quartale bis 26.04.2026"),
                        figure("Umsatz", "2027e", "80", "Mrd. USD", Kind.ESTIMATE, "80,00 Mrd.", "Comdirect Informer"),
                        figure("Ergebnis je Aktie", "2026", "1.3", "USD", Kind.HISTORICAL, "1,30", annual),
                        figure("Ergebnis je Aktie", "letzte 12 Monate", "1.5", "USD", Kind.CURRENT, "1,50", "SEC EDGAR, Summe der vier Quartale bis 26.04.2026"),
                        figure("Eigenkapital", "2026", "25", "Mrd. USD", Kind.HISTORICAL, "25,00 Mrd.", annual),
                        figure("Eigenkapital", "Q1 2027", "30", "Mrd. USD", Kind.HISTORICAL, "30,00 Mrd.", quarter),
                        figure("Aktien im Umlauf", "Q1 2027", "10", "Mrd. Stück", Kind.HISTORICAL, "10,00 Mrd.", quarter)),
                List.of(new DividendRecord("2026", LocalDate.of(2026, 3, 20), new BigDecimal("0.4"), "USD", null, "")), DataAvailability.LOGIN_REQUIRED, List.of(),
                "Der Bericht 10-Q fehlt noch");
    }

    private static FundamentalFigure figure(String label, String period, String value, String unit, Kind kind, String raw, String origin) {
        return new FundamentalFigure(label, period, new BigDecimal(value), unit, kind, raw, origin);
    }

    private static AnalystOpinions locked(String error) {
        return new AnalystOpinions(ISIN, "", Instant.now(), "Comdirect Informer", "", DataAvailability.LOGIN_REQUIRED, false, null, List.of(), error);
    }

    private DeskToolbox tools(Function<String, SecurityFundamentals> fundamentals, Function<String, AnalystOpinions> analysts) {
        DeskToolbox toolbox = new DeskToolbox();
        build(fundamentals, analysts).register(toolbox);
        return toolbox;
    }

    private CompanyTools build(Function<String, SecurityFundamentals> fundamentals, Function<String, AnalystOpinions> analysts) {
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) { return fundamentals.apply(isin); }
            @Override public AnalystOpinions collectAnalysts(String isin) { return analysts.apply(isin); }
            @Override public AnalystReport collectReport(String isin, AnalystRating rating) { return report.apply(rating); }
        };
        SecurityLookup lookup = new SecurityLookup(List.of(() -> List.of(new SecurityLookup.Security(ISIN, "", "DEMO", "Demo Chips Corp."),
                new SecurityLookup.Security("DE0005557508", "", "", "Demo Bank AG"))), null);
        CompanyFactsPort facts = new CompanyFactsPort() {
            @Override public String provider() { return "estimates"; }
            @Override public String label() { return "Schätzer"; }
            @Override public List<Part> facts(String symbol) {
                return List.of(new Part("Empfehlungen der Analysten", List.of("2026-12-01: kaufen 30"), ""), new Part("Nächster Zahlentermin", List.of("2027-02-24"), ""));
            }
        };
        MarketContext context = new MarketContext(List::of, null, List.of(), null, null, Clock.systemUTC()).withFacts(List.of(facts));
        return new CompanyTools(lookup, new SecurityInformation(port, store, () -> Duration.ofDays(7)), null, () -> context, RATES, weight, worker, ZoneId.of("Europe/Berlin"));
    }

    private static String call(DeskToolbox toolbox, String name, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) toolbox.find(name).orElseThrow().handler().call(arguments)).text().replaceAll("(gelesen|abgefragt) \\d.*?(?=[\\n)])", "$1 ·");
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class Kept implements SecurityInfoStore {
        private final List<SecurityFundamentals> fundamentals = new ArrayList<>();
        private final List<AnalystOpinions> analysts = new ArrayList<>();

        @Override public synchronized Optional<SecurityFundamentals> latestFundamentals(String isin) { return fundamentals.stream().filter(one -> one.isin().equals(isin)).findFirst(); }
        @Override public synchronized List<SecurityFundamentals> fundamentalsHistory(String isin) { return List.copyOf(fundamentals); }
        @Override public synchronized void appendFundamentals(SecurityFundamentals snapshot) { fundamentals.add(0, snapshot); }
        @Override public synchronized Optional<AnalystOpinions> latestAnalysts(String isin) { return analysts.stream().filter(one -> one.isin().equals(isin)).findFirst(); }
        @Override public synchronized List<AnalystOpinions> analystHistory(String isin) { return List.copyOf(analysts); }
        @Override public synchronized void appendAnalysts(AnalystOpinions snapshot) { analysts.add(0, snapshot); }

        private HouseComparison houses = HouseComparison.NONE;
        @Override public HouseComparison houses() { return houses; }
    }
}
