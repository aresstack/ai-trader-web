package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.BriefingFacts.Compared;
import com.aresstack.aitrader.application.briefing.BriefingFacts.Neighbour;
import com.aresstack.aitrader.application.briefing.BriefingFacts.Neighbourhood;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The assembled page: every card's answer worked out from the facts that are known. */
class StockBriefingTest {
    private static final Instant NOW = Instant.parse("2026-03-04T19:30:00Z");
    private final Subject chip = Subject.of(Market.share(Market.CHIP, "Demo Chip Corp"), Market.listing(Market.CHIP, "NYSE", "USD"), Market.MAP);

    private static BriefingFacts prices(double lastPercent) {
        return BriefingFacts.none().with(BriefingFacts.PRICES, Market.series(Market.CHIP, "Demo Chip Corp", "USD", Market.quiet(260, 100, lastPercent)), NOW);
    }

    private static Neighbour peer(String isin, String name, double lastPercent, CompanyFigures figures) {
        return new Neighbour(isin, name, Market.series(isin, name, "USD", Market.quiet(60, 50, lastPercent)), figures);
    }

    private static BriefingFacts surrounded(BriefingFacts facts, double peers, double market) {
        return facts.with(BriefingFacts.PEERS, new Neighbourhood("Halbleiter", List.of(peer(Market.CHIP_B, "Beta Silicon", peers, null),
                        peer(Market.CHIP_C, "Gamma Wafer", peers, null), peer(Market.CHIP_D, "Delta Logic", peers, null))), NOW)
                .with(BriefingFacts.MARKET, new Compared(Market.SP500, "S&P 500", Market.series(Market.SP500, "S&P 500", "", Market.quiet(60, 5000, market))), NOW);
    }

    private StockBriefing page(BriefingFacts facts) {
        return StockBriefing.of(chip, facts, null, NOW);
    }

    @Test void anEmptyPageAnswersNothingAndBreaksNowhere() {
        StockBriefing page = page(BriefingFacts.none());
        assertNull(page.price());
        assertEquals("USD", page.currency());
        assertTrue(page.range().isEmpty() && page.move().isEmpty() && page.explanations().isEmpty() && page.peers().isEmpty() && page.news().isEmpty());
        assertTrue(page.business().isEmpty() && page.valuation().measures().isEmpty() && page.reactions().isEmpty() && page.dates().dates().isEmpty());
        assertTrue(page.assessment().isEmpty());
        assertTrue(BriefingDigest.text(page, "").contains("Dazu liegen keine Daten vor: Kurse, Geschäftszahlen, Analysten, Nachrichten."));
    }

    @Test void aFallTogetherWithTheIndustryNeedsNoReasonOfItsOwn() {
        StockBriefing.Explanation why = page(surrounded(prices(-4), -3.8, -0.4)).explanations().getFirst();
        assertEquals("Halbleiter", why.sector());
        assertEquals(3, why.peers());
        assertEquals("S&P 500", why.market());
        assertEquals(-3.8, why.comparison().sector(), 0.001);
        assertTrue(why.comparison().explained());
        assertEquals("Kein eigener Anlass, die Umgebung bewegt sich genauso", why.reason());
    }

    @Test void aLonelyFallWithoutAFindingIsCalledThat() {
        StockBriefing.Explanation why = page(surrounded(prices(-6), 0.2, 0.1)).explanations().getFirst();
        assertFalse(why.comparison().explained());
        assertEquals("Kein Anlass gefunden", why.reason());
    }

    @Test void aLonelyFallAfterFiguresNamesThem() {
        BriefingFacts facts = surrounded(prices(-6), 0.2, 0.1).with(BriefingFacts.CALENDAR, List.of(
                Samples.entry(EventKind.EARNINGS_RELEASE, Samples.TODAY.minusDays(1), MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, Samples.earnings("2.00", "1.70"))), NOW);
        StockBriefing.Explanation why = page(facts).explanations().getFirst();
        assertTrue(why.reason().toLowerCase().contains("zahlen"), why.reason());
    }

    @Test void onAQuietDayTheLastLargeMoveIsExplainedToo() {
        List<DailyBar> bars = new ArrayList<>(Market.quiet(120, 100, 0.2));
        // Six sessions ago the price fell by twelve percent and stayed there.
        for (int i = bars.size() - 7; i < bars.size(); i++) bars.set(i, new DailyBar(bars.get(i).session(), null, null, null, bars.get(i).close().multiply(new BigDecimal("0.88")), null));
        StockBriefing page = page(BriefingFacts.none().with(BriefingFacts.PRICES, Market.series(Market.CHIP, "Demo Chip Corp", "USD", bars), NOW));
        assertEquals(2, page.explanations().size());
        assertEquals(MoveComparison.Verdict.QUIET, page.explanations().getFirst().comparison().verdict());
        assertTrue(page.explanations().getLast().move().percent() < -10);
        assertEquals(bars.get(bars.size() - 7).session(), page.explanations().getLast().move().session());
    }

    /** Whole years, and since the last one two quarters. */
    private static SecurityFundamentals sinceTheYear(String currency, String earned) {
        List<FundamentalFigure> figures = new ArrayList<>(List.of(
                Samples.figure("Ergebnis je Aktie", "2025", "4", currency), Samples.figure("Umsatz", "2025", "1000", "Mio. " + currency), Samples.figure("Dividende je Aktie", "2025", "1", currency),
                Samples.figure("Ergebnis je Aktie", "letzte 12 Monate", earned, currency), Samples.figure("Umsatz", "letzte 12 Monate", "1200", "Mio. " + currency),
                Samples.figure("Operativer Cashflow", "letzte 12 Monate", "360", "Mio. " + currency), Samples.figure("Dividende je Aktie", "letzte 12 Monate", "1.8", currency),
                Samples.figure("Jahresüberschuss", "letzte 12 Monate", earned.startsWith("-") ? "-100" : "150", "Mio. " + currency)));
        for (String quarter : List.of("Q2 2026", "Q1 2026", "Q4 2025", "Q3 2025")) {
            figures.add(new FundamentalFigure("Umsatz", quarter, new BigDecimal("300"), "Mio. " + currency, FundamentalFigure.Kind.HISTORICAL, null));
            figures.add(new FundamentalFigure("Eigenkapital", quarter, new BigDecimal("600"), "Mio. " + currency, FundamentalFigure.Kind.HISTORICAL, null));
            figures.add(new FundamentalFigure("Aktien im Umlauf", quarter, new BigDecimal("40"), "Mio.", FundamentalFigure.Kind.HISTORICAL, null));
        }
        return new SecurityFundamentals(Market.CHIP, "", "Demo Chip Corp", NOW, "Demo", "", DataAvailability.AVAILABLE, false, null, figures, List.of(), null);
    }

    private StockBriefing at90(SecurityFundamentals company) {
        return StockBriefing.of(chip, prices(1).with(BriefingFacts.COMPANY, List.of(company), NOW), new StockBriefing.Quote(new BigDecimal("90"), null, "USD", NOW, true), NOW);
    }

    private static double ratio(StockBriefing page, CompanyFigure figure) {
        return page.ratios().get(figure).doubleValue();
    }

    @Test void todaysPriceIsSetAgainstTheLastTwelveMonths() {
        StockBriefing page = at90(sinceTheYear("USD", "3.6"));
        assertEquals(25, ratio(page, CompanyFigure.PE), 1e-6);
        assertEquals(3, ratio(page, CompanyFigure.PS), 1e-6, "40 million shares of 90 against 1.2 billion of revenue");
        assertEquals(6, ratio(page, CompanyFigure.PB), 1e-6);
        assertEquals(10, ratio(page, CompanyFigure.PCF), 1e-6);
        assertEquals(2, ratio(page, CompanyFigure.DIVIDEND_YIELD), 1e-6);
        assertEquals(3.6e9, ratio(page, CompanyFigure.MARKET_VALUE), 1);
        assertEquals(25, ratio(page, CompanyFigure.EQUITY_RETURN), 1e-6, "150 million earned with 600 million of its own");
        assertEquals(page.valuation().measure(Valuation.Kind.EARNINGS).orElseThrow().now(), page.ratios().get(CompanyFigure.PE), "the same number as on the page");
    }

    @Test void aLossHasNoPriceAndAnUnknownRateNoRatio() {
        StockBriefing loss = at90(sinceTheYear("USD", "-2.5"));
        assertFalse(loss.ratios().containsKey(CompanyFigure.PE));
        assertTrue(ratio(loss, CompanyFigure.EQUITY_RETURN) < 0, "a loss eats up what the company owns");
        assertEquals(3, ratio(loss, CompanyFigure.PS), 1e-6);
        // Without a rate a price in dollars says nothing about a profit in yen; what the company does with its own money does.
        assertEquals(java.util.Set.of(CompanyFigure.EQUITY_RETURN), at90(sinceTheYear("JPY", "3.6")).ratios().keySet());
        assertTrue(page(prices(1)).ratios().isEmpty());
    }

    @Test void theLivePriceAtTheHomeMarketCountsAndAForeignOneDoesNot() {
        BriefingFacts facts = prices(1);
        BigDecimal close = facts.value(BriefingFacts.PRICES).orElseThrow().bars().getLast().close();
        StockBriefing live = StockBriefing.of(chip, facts, new StockBriefing.Quote(new BigDecimal("90"), null, "USD", NOW, true), NOW);
        assertEquals(new BigDecimal("90"), live.price());
        assertEquals(-10, live.move().orElseThrow().percent(), 0.5, "gegen den Schluss des Vortags, nicht gegen den alten Stand von heute");
        assertEquals(new BigDecimal("90"), live.range().orElseThrow().low());
        StockBriefing abroad = StockBriefing.of(chip, facts, new StockBriefing.Quote(new BigDecimal("80"), null, "EUR", NOW, false), NOW);
        assertEquals(close, abroad.price());
        assertEquals("USD", abroad.currency());
        StockBriefing nextMorning = StockBriefing.of(chip, facts, new StockBriefing.Quote(new BigDecimal("110"), null, "USD", Instant.parse("2026-03-05T15:00:00Z"), true),
                Instant.parse("2026-03-05T15:00:00Z"));
        assertEquals(Samples.TODAY, nextMorning.move().orElseThrow().previous(), "der letzte Schluss ist der von gestern");
    }

    private static SecurityFundamentals company(CompanyProfile profile, FundamentalFigure... figures) {
        return new SecurityFundamentals(Market.CHIP, "", "Demo Chip Corp", Instant.parse("2026-03-01T10:00:00Z"), "Demo", "", DataAvailability.AVAILABLE, false,
                profile, List.of(figures), List.of(), null);
    }

    @Test void valuationUsesTheOwnPastAndTheNeighbours() {
        CompanyFigures cheap = Samples.figures(Samples.years("Ergebnis je Aktie", "USD", 5));
        BriefingFacts facts = prices(0).with(BriefingFacts.COMPANY, List.of(company(null, Samples.years("Ergebnis je Aktie", "USD", 2, 2, 2, 2, 5))), NOW)
                .with(BriefingFacts.PEERS, new Neighbourhood("Halbleiter", List.of(peer(Market.CHIP_B, "Beta Silicon", 0, cheap), peer(Market.CHIP_C, "Gamma Wafer", 0, cheap),
                        peer(Market.CHIP_D, "Delta Logic", 0, cheap), new Neighbour(Market.BANK, "Ohne Daten", null, null))), NOW);
        StockBriefing page = page(facts);
        Valuation.Measure earnings = page.valuation().measure(Valuation.Kind.EARNINGS).orElseThrow();
        assertEquals("KGV 20", earnings.number());
        assertEquals(10, earnings.peers().doubleValue(), 0.2);
        assertEquals("teurer als ähnliche Werte", earnings.peerWord());
        assertEquals(4, page.peers().size());
        assertEquals(10, page.peers().getFirst().pe().doubleValue(), 0.2);
        assertNull(page.peers().getLast().price());
    }

    /** A Swiss company: its share is read in Germany in euros, its books are in francs, and so are its neighbours'. */
    private static StockBriefing swiss(CurrencyRates rates) {
        String isin = "CH0000000013";
        Subject subject = Subject.of(Market.share(isin, "Demo Pharma"), Market.listing(isin, "ETR", "EUR"), Market.MAP);
        List<DailyBar> bars = new ArrayList<>();
        for (int year = 2023; year <= 2025; year++) bars.add(Samples.bar(LocalDate.of(year, 12, 30), 60 + 10 * (year - 2023)));
        bars.addAll(Samples.bars(Samples.TODAY, 99, 100));
        List<Neighbour> peers = new ArrayList<>();
        for (String peer : List.of("CH0000000021", "CH0000000039", "CH0000000047")) {
            peers.add(new Neighbour(peer, "Demo " + peer, Market.series(peer, "Demo", "EUR", Samples.bars(Samples.TODAY, 50, 50)), Samples.figures(Samples.years("Ergebnis je Aktie", "CHF", 4))));
        }
        AnalystConsensus consensus = new AnalystConsensus(8, 4, 0, 12, new BigDecimal("100"), new BigDecimal("120"), new BigDecimal("90"), "CHF", Samples.TODAY, false);
        BriefingFacts facts = BriefingFacts.none().with(BriefingFacts.PRICES, Market.series(isin, "Demo Pharma", "EUR", bars), NOW)
                .with(BriefingFacts.COMPANY, List.of(company(null, Samples.years("Ergebnis je Aktie", "CHF", 3, 3.5, 4))), NOW)
                .with(BriefingFacts.PEERS, new Neighbourhood("Pharma", peers), NOW)
                .with(BriefingFacts.ANALYSTS, new AnalystOpinions(isin, "Demo Pharma", NOW, "Demo", "", DataAvailability.AVAILABLE, false, consensus, List.of(), null), NOW);
        return StockBriefing.of(subject, facts, null, NOW, rates);
    }

    @Test void aCompanyThatReportsInFrancsIsComparedWithItsPriceInEuros() {
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB",
                List.of(LocalDate.of(2023, 12, 29), LocalDate.of(2024, 12, 30), LocalDate.of(2025, 12, 30), LocalDate.of(2026, 3, 3)), Map.of("CHF", new double[]{0.75, 0.80, 0.90, 0.80}))),
                Clock.fixed(NOW, ZoneId.of("Europe/Berlin")), Runnable::run);
        StockBriefing page = swiss(rates);
        Valuation.Measure earnings = page.valuation().measure(Valuation.Kind.EARNINGS).orElseThrow();
        assertEquals(20, earnings.now().doubleValue(), 1e-9, "100 euros are 80 francs, the profit is 4");
        assertEquals(16, earnings.usual().doubleValue(), 1e-9, "45 of 3, 56 of 3.50 and 72 of 4 at the rate of each year's last day are 15, 16 and 18");
        assertEquals(10, earnings.peers().doubleValue(), 1e-9, "50 euros are 40 francs");
        assertEquals(10, page.peers().getFirst().pe().doubleValue(), 1e-9);
        assertEquals(25, page.toTarget(page.price(), page.currency()).orElseThrow(), 1e-9, "100 francs against 80");
        assertTrue(page.assessment().strengths().stream().anyMatch(point -> point.text().equals("Analysten sehen Luft nach oben")));
        assertTrue(BriefingDigest.text(page, "").contains("(+25 % zum Kurs)"), BriefingDigest.text(page, ""));
    }

    @Test void beforeTheRateHasArrivedNothingIsSetAgainstEachOther() {
        StockBriefing page = swiss(CurrencyRates.none());
        assertTrue(page.valuation().measures().isEmpty());
        assertNull(page.peers().getFirst().pe());
        assertTrue(page.toTarget(page.price(), page.currency()).isEmpty());
    }

    @Test void theFiscalYearsEndIsReadFromTheProfile() {
        assertEquals(MonthDay.of(12, 31), fiscalYear(null));
        assertEquals(MonthDay.of(9, 30), fiscalYear("01.10. - 30.09."));
        assertEquals(MonthDay.of(1, 31), fiscalYear("Ende Januar"));
        assertEquals(MonthDay.of(6, 30), fiscalYear("30.06."));
        assertEquals(MonthDay.of(12, 31), fiscalYear("unbekannt 45.77."));
    }

    private MonthDay fiscalYear(String value) {
        CompanyProfile profile = value == null ? null : new CompanyProfile("Demo", "", "", "", "", Map.of("Geschäftsjahresende", value));
        return page(BriefingFacts.none().with(BriefingFacts.COMPANY, List.of(company(profile)), NOW)).fiscalYearEnd();
    }

    @Test void strengthsAndWeaknessesStandOnNumbers() {
        FundamentalFigure[] figures = Samples.join(Samples.years("Umsatz", "Mio. USD", 100, 130, 170, 220, 300), Samples.years("Jahresüberschuss", "Mio. USD", 5, 8, 14, 30, 60),
                Samples.years("Finanzschulden", "Mio. USD", 700, 700, 700, 700, 700), Samples.years("Ergebnis je Aktie", "USD", 1, 1.5, 2, 3, 4));
        Assessment assessment = page(prices(0).with(BriefingFacts.COMPANY, List.of(company(null, figures)), NOW)).assessment();
        assertFalse(assessment.written());
        assertEquals("Der Umsatz wächst kräftig", assessment.strengths().getFirst().text());
        assertEquals("Umsatz 2021: 100 Mio. $, 2025: 300 Mio. $", assessment.strengths().getFirst().evidence());
        assertTrue(assessment.strengths().size() <= Assessment.MOST);
        assertEquals("Hohe Schulden", assessment.weaknesses().getFirst().text());
        Assessment loss = page(BriefingFacts.none().with(BriefingFacts.COMPANY, List.of(company(null, Samples.join(Samples.years("Umsatz", "Mio. USD", 100, 90, 80),
                Samples.years("Jahresüberschuss", "Mio. USD", -5, -8, -14)))), NOW)).assessment();
        assertEquals(List.of("Die Firma macht Verlust", "Der Umsatz schrumpft"), loss.weaknesses().stream().map(Assessment.Point::text).toList());
    }

    @Test void aLossInOneQuarterIsNotCalledALossOfTheCompany() {
        StockBriefing page = page(BriefingFacts.none().with(BriefingFacts.COMPANY, List.of(company(null, Samples.figure("Umsatz", "Q3 2026", "150", "Mio. USD"), Samples.figure("Umsatz", "Q3 2025", "100", "Mio. USD"),
                Samples.figure("Jahresüberschuss", "Q3 2026", "-5", "Mio. USD"), Samples.figure("Jahresüberschuss", "Q2 2026", "40", "Mio. USD"))), NOW));
        assertEquals(new Assessment.Point("Der Umsatz wächst kräftig", "Umsatz Q3 2025: 100 Mio. $, Q3 2026: 150 Mio. $"), page.assessment().strengths().getFirst());
        assertEquals(List.of(new Assessment.Point("Zuletzt ein Quartal mit Verlust", "Ergebnis Q3 2026: −5 Mio. $")), page.assessment().weaknesses());
        String text = BriefingDigest.text(page, "");
        assertTrue(text.contains("Geschäftsverlauf: Letztes Quartal: Wächst, macht aber Verlust. Einen Jahresbericht gibt es noch nicht."), text);
        assertTrue(text.contains("- Umsatz: Q3 2025 100 Mio. $, Q3 2026 150 Mio. $"), text);
    }

    @Test void anAdvisorsAnswerIsReadLineByLine() {
        Assessment read = Assessment.parse("""
                Hier sind die Punkte:
                + **Wächst schnell** | Umsatz 2025: 300 Mio. $
                + Kaum Schulden. | Schulden 2025: 5 Mio. $
                + Hohe Marge
                + Ein vierter Punkt | zu viel
                – Teuer bewertet | KGV 40, üblich 25
                - Hängt an einem Kunden |
                Ich hoffe, das hilft.
                """, "Nora", NOW);
        assertEquals(List.of("Wächst schnell", "Kaum Schulden", "Hohe Marge"), read.strengths().stream().map(Assessment.Point::text).toList());
        assertEquals("Umsatz 2025: 300 Mio. $", read.strengths().getFirst().evidence());
        assertEquals(List.of("Teuer bewertet", "Hängt an einem Kunden"), read.weaknesses().stream().map(Assessment.Point::text).toList());
        assertTrue(read.written());
        assertTrue(Assessment.parse("Dazu kann ich nichts sagen.", "Nora", NOW).isEmpty());
        assertTrue(Assessment.parse(null, "Nora", NOW).isEmpty());
    }

    @Test void theTextForAdvisorsNamesNumbersAndGaps() {
        BriefingFacts facts = surrounded(prices(-6), 0.2, 0.1).with(BriefingFacts.COMPANY, List.of(company(null, Samples.join(
                Samples.years("Umsatz", "Mio. USD", 100, 130, 170), Samples.years("Jahresüberschuss", "Mio. USD", 5, 8, 14), Samples.years("Ergebnis je Aktie", "USD", 1, 1.5, 2)))), NOW);
        String text = BriefingDigest.text(page(facts), "Entwickelt Chips für Rechenzentren.");
        assertTrue(text.startsWith("Demo Chip Corp (Aktie, " + Market.CHIP + ")\nGeschäft: Entwickelt Chips"), text);
        assertTrue(text.contains("Branche Halbleiter +0,2 %") && text.contains("S&P 500 +0,1 %") && text.contains("Kein Anlass gefunden"), text);
        assertTrue(text.contains("- Umsatz: 2023 100 Mio. $, 2024 130 Mio. $, 2025 170 Mio. $"), text);
        assertTrue(text.contains("Ähnliche Werte (Halbleiter): Beta Silicon +0,2 %"), text);
        assertTrue(text.endsWith("Dazu liegen keine Daten vor: Analysten, Nachrichten."), text);
    }
}
