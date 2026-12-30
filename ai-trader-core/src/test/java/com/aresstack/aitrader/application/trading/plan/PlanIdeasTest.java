package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntToDoubleFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sentences a plan can start with. */
class PlanIdeasTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    /** @param close by the number of days ago, 1 for yesterday */
    private static PlanBasis basis(int count, IntToDoubleFunction close, double price) {
        List<Candle> days = new ArrayList<>();
        for (int ago = count; ago >= 1; ago--) {
            BigDecimal at = BigDecimal.valueOf(close.applyAsDouble(ago));
            days.add(new Candle(TODAY.minusDays(ago).atStartOfDay(TradingFixtures.ZONE).toInstant(), at, at.add(BigDecimal.ONE), at.subtract(BigDecimal.ONE), at, 1000));
        }
        return new PlanBasis(DemoMarket.UNDERLYING, TradingFixtures.UNDERLYING_LISTING, days, days, TradingFixtures.ZONE, TODAY, null, BigDecimal.valueOf(price), 1.0);
    }

    private static List<String> course(PlanBasis basis) {
        return PlanIdeas.course(basis).stream().map(PlanIdea::text).toList();
    }

    @Test void aPullbackInARiseIsCalledOne() {
        // Up from 100 to 200 in a year, eight percent down in the last ten days.
        List<String> said = course(basis(260, ago -> ago > 10 ? 200 - (ago - 10) * 0.4 : 200 - (10 - ago) * 1.8, 184));
        assertEquals("Rücksetzer im Aufwärtstrend: 8,5 % unter dem Hoch vom 20. Februar, aber weiter über dem Schnitt der letzten 200 Tage.", said.get(0));
    }

    @Test void aFallWithoutARiseIsNotDressedUp() {
        List<String> said = course(basis(260, ago -> 100 + ago * 0.5, 100));
        assertEquals("Stark gefallen: 24 % unter dem Hoch vom 1. Januar. Ich setze auf eine Erholung.", said.get(0));
        assertTrue(said.get(1).startsWith("Nahe am Tief vom 1. März"), said.toString());
    }

    @Test void aYearHighAndAQuietShareAreToldToo() {
        assertTrue(course(basis(260, ago -> 200 - ago * 0.3, 201)).contains("So hoch wie seit einem Jahr nicht. Ich setze darauf, dass die Stärke anhält."));
        assertEquals(List.of("Seitwärts seit drei Monaten: Der Kurs steht in der unteren Hälfte der Spanne. Ich setze auf den Weg zurück zum oberen Rand."),
                course(basis(100, ago -> 100 + 6 * Math.sin(ago / 5.0), 98.5)));
        assertEquals(List.of(), course(basis(30, ago -> 100, 100)), "too young to say anything");
    }

    @Test void aFallComesWithItsReason() {
        PullbackStock stock = stock();
        PullbackDrop drop = new PullbackDrop(-8.42, 91.6, null, 100, TODAY.minusDays(7), TODAY.minusDays(1), null, -5);
        Pullback fall = new Pullback(stock, PullbackSpan.WEEK, drop, null, null, null, null, null, null, null, null);
        assertEquals("Rücksetzer: 8,4 % in einer Woche, ohne dass ein Grund zu finden ist.", PlanIdeas.pullback(fall).get(0).text());
        Pullback known = fall.with(CauseFinding.of(List.of(new PullbackCause(CauseKind.MARKET, "der ganze Markt hat nachgegeben", List.of(), 1)), List.of(), List.of(), TradingFixtures.NOW), null);
        assertEquals("Rücksetzer: 8,4 % in einer Woche. Grund: der ganze Markt hat nachgegeben.", PlanIdeas.pullback(known).get(0).text());
        Pullback small = new Pullback(stock, PullbackSpan.WEEK, new PullbackDrop(-1.2, 98.8, null, 100, TODAY.minusDays(7), TODAY.minusDays(1), null, -1),
                null, null, null, null, null, null, null, null);
        assertEquals(List.of(), PlanIdeas.pullback(small));
    }

    private static PullbackStock stock() {
        return new PullbackStock("DE0000000001", "Demo Industrie AG", DemoMarket.UNDERLYING, TradingFixtures.UNDERLYING_LISTING, "", "DE");
    }

    /** An idea about the share, with its prices as its home market has them. */
    private static IdeaEntry idea(String currency) {
        IdeaSecurity share = new IdeaSecurity(DemoMarket.UNDERLYING.isin(), DemoMarket.UNDERLYING.id(), "DEMO", "Demo Industrie", currency, "", "");
        return IdeaEntry.open(new TradeIdea("one", share, Horizon.DAYS, TradingFixtures.NOW, TODAY, null, PriceLevels.of(125, 120, 140), "Dreht am Jahrestief",
                List.of(new IdeaReason("test", ReasonOrigin.CHART, "Dreht am Jahrestief", "Tageskurse", 30)), List.of(), "", List.of(), null, List.of("test"),
                TradeIdea.RULES, List.of(), List.of()));
    }

    @Test void anIdeaInDollarsBringsItsPricesInTheCurrencyOfThePlan() {
        PlanBasis basis = basis(80, ago -> 100, 100);
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(TODAY),
                Map.of("USD", new double[] {1.25}))), Clock.fixed(TODAY.atTime(12, 0).atZone(TradingFixtures.ZONE).toInstant(), TradingFixtures.ZONE), Runnable::run);
        PlanIdea converted = PlanIdeas.ideas(List.of(idea("USD")), basis, rates).get(0);
        assertEquals("Dreht am Jahrestief.", converted.text());
        assertEquals(new PlanIdea.Prices(new BigDecimal("100.00"), new BigDecimal("96.00"), new BigDecimal("112.00"), "EUR"), converted.prices());
        assertEquals(new PlanIdea.Prices(new BigDecimal("125.00"), new BigDecimal("120.00"), new BigDecimal("140.00"), "EUR"),
                PlanIdeas.ideas(List.of(idea("EUR")), basis, rates).get(0).prices(), "prices of the same money stay to the cent");
        assertNull(PlanIdeas.ideas(List.of(idea("USD")), basis, CurrencyRates.none()).get(0).prices(), "without a rate the sentence remains, the prices do not");
    }

    @Test void reportsAreOfferedNewestFirst() {
        Instant now = TradingFixtures.NOW;
        List<PlanIdea> news = PlanIdeas.news(List.of(new NewsHeadline("1", now.minus(3, ChronoUnit.DAYS), "Demo Industrie senkt Prognose", "Agentur A"),
                new NewsHeadline("2", now.minus(1, ChronoUnit.HOURS), "Demo Industrie gewinnt Großauftrag", "Agentur B")));
        assertEquals("Demo Industrie gewinnt Großauftrag", news.get(0).text());
        assertEquals("Agentur B", news.get(0).source());
        PlanBasis basis = basis(80, ago -> 100, 100);
        assertEquals(List.of("heute", "vor 3 Tagen"), news.stream().map(idea -> PlanIdeas.ago(idea.at(), basis)).toList());
    }
}
