package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.Valuation.Answer;
import com.aresstack.aitrader.application.briefing.Valuation.Kind;
import com.aresstack.aitrader.application.briefing.Valuation.Level;
import com.aresstack.aitrader.application.briefing.Valuation.Peer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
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
}
