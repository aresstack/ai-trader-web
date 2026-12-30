package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.Valuation.Answer;
import com.aresstack.aitrader.application.briefing.Valuation.Kind;
import com.aresstack.aitrader.application.briefing.Valuation.Level;
import com.aresstack.aitrader.application.briefing.Valuation.Peer;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.application.briefing.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

class ValuationTest {
    @Test void theProvidersMultiplesOfTheLastYearsSayWhatIsUsual() {
        var figures = figures(join(years("KGV", "", 20, 22, 18, 21, 19), years("Ergebnis je Aktie", "EUR", 4, 4, 5, 5, 6)));
        Valuation valuation = Valuation.of(number("84"), "EUR", figures, Map.of(), List.of());
        Valuation.Measure earnings = valuation.measure(Kind.EARNINGS).orElseThrow();
        assertEquals(14, earnings.now().doubleValue(), 1e-6, "today's price against the profit of the last year");
        assertEquals("Geschäftsjahr 2025", earnings.basis());
        assertEquals(20, earnings.usual().doubleValue());
        assertEquals(5, earnings.years());
        assertEquals(Level.CHEAPER, earnings.againstPast());
        assertEquals("günstiger als üblich", earnings.word());
        assertEquals("", earnings.peerWord());
        assertEquals("KGV 14", earnings.number());
        assertEquals("KGV heute: 14 (Geschäftsjahr 2025)\nÜblich in den letzten 5 Jahren: 20", earnings.details());
        assertEquals(Answer.CHEAP, valuation.answer());
    }

    @Test void multiplesAreComputedWhenTheProviderStatesOnlyTheBusiness() {
        // The way US companies arrive: figures without any price, the year-end prices come from the daily bars.
        var figures = figures(join(years("Ergebnis je Aktie", "USD", 2, 2, 2.5, 2.5), years("Umsatz", "Mio. USD", 1000, 1000, 1000, 1000),
                years("Jahresüberschuss", "Mio. USD", 100, 100, 125, 125),
                new com.aresstack.aitrader.domain.FundamentalFigure[]{figure("Ergebnis je Aktie", "letzte 12 Monate", "3", "USD"),
                        figure("Umsatz", "letzte 12 Monate", "1200", "Mio. USD"), figure("Aktien im Umlauf", "aktuell", "60", "Mio.")}));
        Map<Integer, BigDecimal> closes = Map.of(2022, number("40"), 2023, number("40"), 2024, number("50"), 2025, number("50"));
        Valuation valuation = Valuation.of(number("90"), "USD", figures, closes, List.of());
        Valuation.Measure earnings = valuation.measure(Kind.EARNINGS).orElseThrow();
        assertEquals(30, earnings.now().doubleValue(), 1e-6);
        assertEquals("letzte 12 Monate", earnings.basis());
        assertEquals(20, earnings.usual().doubleValue(), 1e-6);
        assertEquals("teurer als üblich", earnings.word());
        Valuation.Measure sales = valuation.measure(Kind.SALES).orElseThrow();
        assertEquals(4.5, sales.now().doubleValue(), 1e-6, "90 a share, 60 million shares, 1.2 billion revenue");
        assertEquals(2.25, sales.usual().doubleValue(), 1e-6, "50 million shares follow from profit and profit per share");
        assertEquals(Answer.DEAR, valuation.answer());
    }

    @Test void similarCompaniesCountLessThanTheOwnPast() {
        var figures = figures(join(years("KGV", "", 20, 20, 20), years("Ergebnis je Aktie", "EUR", 1, 1, 1)));
        List<Peer> dearer = List.of(new Peer(number("40"), null, null), new Peer(number("44"), null, null), new Peer(number("36"), null, null));
        Valuation valuation = Valuation.of(number("20"), "EUR", figures, Map.of(), dearer);
        Valuation.Measure earnings = valuation.measure(Kind.EARNINGS).orElseThrow();
        assertEquals("wie üblich", earnings.word());
        assertEquals("günstiger als ähnliche Werte", earnings.peerWord());
        assertEquals(3, earnings.peerCount());
        assertEquals(Answer.FAIR, valuation.answer());
        assertEquals("", Valuation.of(number("20"), "EUR", figures, Map.of(), dearer.subList(0, 2)).measure(Kind.EARNINGS).orElseThrow().peerWord(),
                "two companies are no industry");
    }

    @Test void aHighDividendIsAGoodSignAndNoneIsSaidSo() {
        var figures = figures(join(years("Dividendenrendite", "%", 2, 2.2, 1.8), years("Dividende je Aktie", "EUR", 1, 1, 1.5)));
        Valuation.Measure dividend = Valuation.of(number("50"), "EUR", figures, Map.of(), List.of()).measure(Kind.DIVIDEND).orElseThrow();
        assertEquals(3, dividend.now().doubleValue(), 1e-6);
        assertEquals("höher als üblich", dividend.word());
        assertEquals("3 %", dividend.number());
        var none = figures(years("Dividende je Aktie", "EUR", 0, 0, 0));
        assertEquals("zahlt keine", Valuation.of(number("50"), "EUR", none, Map.of(), List.of()).measure(Kind.DIVIDEND).orElseThrow().word());
    }

    @Test void aLossRulesOutTheUsualYardstick() {
        var figures = figures(join(years("Ergebnis je Aktie", "USD", 1, -2, -1), years("Umsatz", "Mio. USD", 100, 100, 100),
                years("KUV", "", 6, 6, 6), years("Aktien im Umlauf", "Mio.", 10, 10, 10)));
        Valuation valuation = Valuation.of(number("30"), "USD", figures, Map.of(), List.of());
        assertTrue(valuation.loss());
        assertTrue(valuation.measure(Kind.EARNINGS).isEmpty());
        assertEquals("Macht Verlust, gemessen am Umsatz eher günstig", valuation.text());
    }

    @Test void anotherCurrencyIsNeverSetAgainstThePrice() {
        // An American depositary receipt: the company reports in yuan, the share trades in dollars.
        var figures = figures(years("Ergebnis je Aktie", "CNY", 5, 5, 5));
        assertTrue(Valuation.of(number("100"), "USD", figures, Map.of(2023, number("90"), 2024, number("90"), 2025, number("90")), List.of()).measures().isEmpty());
        assertEquals("Schwer zu beurteilen", Valuation.of(number("100"), "USD", figures, Map.of(), List.of()).text());
    }

    /** Reference rates per euro at the ends of three years and of yesterday. */
    private static final CurrencyRates RATES = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB",
            List.of(LocalDate.of(2023, 12, 29), LocalDate.of(2024, 12, 31), LocalDate.of(2025, 12, 31), LocalDate.of(2026, 3, 3)),
            Map.of("CHF", new double[]{0.90, 0.95, 0.80, 0.75}, "USD", new double[]{1.10, 1.05, 1.15, 1.25}, "CNY", new double[]{8, 8, 8, 8}, "GBP", new double[]{0.8, 0.8, 0.8, 0.8}))),
            Clock.fixed(Instant.parse("2026-03-04T19:30:00Z"), ZoneId.of("Europe/Berlin")), Runnable::run);

    private static Valuation converted(String isin, String price, String currency, CompanyFigures figures, String... closes) {
        Map<Integer, SharePrices.Close> yearEnds = new java.util.HashMap<>();
        for (int i = 0; i < closes.length; i++) yearEnds.put(2023 + i, new SharePrices.Close(LocalDate.of(2023 + i, 12, 31), number(closes[i])));
        return Valuation.of(new SharePrices(number(price), currency, yearEnds, isin, RATES), figures, List.of());
    }

    @Test void aCompanyThatReportsInFrancsIsJudgedByItsPriceInEuros() {
        // Every price is told in francs at the rate of its day: 60 × 0.90 = 54, 80 × 0.95 = 76, 90 × 0.80 = 72, today 96 × 0.75 = 72.
        var figures = figures(join(years("Ergebnis je Aktie", "CHF", 3, 4, 4.5), years("Dividende je Aktie", "CHF", 1.08, 1.52, 1.44),
                years("Umsatz", "Mio. CHF", 540, 760, 900), years("Jahresüberschuss", "Mio. CHF", 30, 40, 45)));
        Valuation valuation = converted("CH0000000013", "96", "EUR", figures, "60", "80", "90");
        Valuation.Measure earnings = valuation.measure(Kind.EARNINGS).orElseThrow();
        assertEquals(16, earnings.now().doubleValue(), 1e-9, "72 francs against a profit of 4.50; without the rate it would be 21");
        assertEquals(18, earnings.usual().doubleValue(), 1e-9, "the middle one of 18, 19 and 16");
        assertEquals("KGV heute: 16 (Geschäftsjahr 2025, Kurs umgerechnet mit 1 EUR = 0,75000 CHF)\nÜblich in den letzten 3 Jahren: 18", earnings.details());
        Valuation.Measure sales = valuation.measure(Kind.SALES).orElseThrow();
        assertEquals(0.8, sales.now().doubleValue(), 1e-9, "10 million shares of 72 francs, a revenue of 900 million");
        assertEquals(1, sales.usual().doubleValue(), 1e-9, "540 of 540, 760 of 760 and 720 of 900 million");
        Valuation.Measure dividend = valuation.measure(Kind.DIVIDEND).orElseThrow();
        assertEquals(2, dividend.now().doubleValue(), 1e-9);
        assertEquals(2, dividend.usual().doubleValue(), 1e-9);
    }

    @Test void withoutARateTheProvidersOwnNumberStays() {
        var figures = figures(join(years("KGV", "", 20, 20, 20), years("Ergebnis je Aktie", "NOK", 5, 5, 5)));
        Valuation.Measure earnings = converted("NO0000000017", "20", "EUR", figures).measure(Kind.EARNINGS).orElseThrow();
        assertEquals(20, earnings.now().doubleValue());
        assertEquals("Geschäftsjahr 2025", earnings.basis());
    }

    @Test void aDepositaryReceiptIsNoShareOfTheCompany() {
        // One receipt stands for five shares, the profit is stated for one of them: converted, the multiple would be five times too high.
        var foreign = figures(years("Ergebnis je Aktie", "CNY", 8, 8, 8));
        assertTrue(converted("US0000000093", "100", "USD", foreign, "90", "90", "90").measures().isEmpty());
        assertEquals(12.5, converted("KY0000000093", "12.5", "EUR", foreign).measure(Kind.EARNINGS).orElseThrow().now().doubleValue(), 1e-9, "the share itself, quoted in Germany");
        // An American company at a German venue is no receipt.
        var american = figures(years("Ergebnis je Aktie", "USD", 5, 5, 5));
        assertEquals(20, converted("US0000000093", "80", "EUR", american).measure(Kind.EARNINGS).orElseThrow().now().doubleValue(), 1e-9, "80 euros are 100 dollars");
    }

    @Test void penceArePenceWhoeverStatesThem() {
        assertEquals(10, pounds("1200", "GBX", "GBP", 1.2), 1e-9, "a price in pence, a profit in pounds");
        assertEquals(10, pounds("1200", "GBX", "GBp", 120), 1e-9);
        assertEquals(10, pounds("15", "EUR", "GBP", 1.2), 1e-9, "15 euros are 12 pounds");
        assertEquals(10, pounds("15", "EUR", "GBp", 120), 1e-9);
        assertEquals(10, pounds("15", "EUR", "Pence", 120), 1e-9);
    }

    private static double pounds(String price, String currency, String unit, double profit) {
        return converted("GB0000000009", price, currency, figures(years("Ergebnis je Aktie", unit, profit))).measure(Kind.EARNINGS).orElseThrow().now().doubleValue();
    }
}
