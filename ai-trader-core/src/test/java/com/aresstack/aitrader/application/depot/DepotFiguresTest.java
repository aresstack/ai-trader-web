package com.aresstack.aitrader.application.depot;

import com.aresstack.aitrader.application.depot.DepotRisk.Kind;
import com.aresstack.aitrader.application.depot.DepotRisk.Statement;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.SimpleProducts;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/** Risk, spread and course of a depot, with invented holdings. */
class DepotFiguresTest {
    private static final LocalDate TODAY = SimpleProducts.TODAY;

    private static MarketBeta beta(String index, double beta) {
        return new MarketBeta("X", index, beta, 0.7, 250, TODAY);
    }

    private static DepotPart share(String name, String industry, double value, MarketBeta beta) {
        return new DepotPart(name, name, name, "Aktien", false, industry, "EUR", value, 10.0, 50.0, null, beta, false, null);
    }

    private static DepotPart call(double value, Integer days, MarketBeta beta) {
        ProductSituation situation = SimpleProducts.situation(SimpleProducts.terms(ProductType.CLASSIC_CALL, "80", null, null, days), days, null);
        return new DepotPart("Call Alpha", "Alpha", "Alpha", "Optionsscheine", true, "Halbleiter", "USD", value, null, null, TODAY.plusDays(days), beta, false, situation);
    }

    private static Statement find(List<Statement> all, Kind kind) {
        return all.stream().filter(one -> one.kind() == kind).findFirst().orElse(null);
    }

    @Test void aFallingMarketCostsWhatEachHoldingFollowsIt() {
        List<Statement> risk = DepotRisk.of(List.of(share("Alpha", "", 1000, beta("DAX", 1.5)), share("Beta", "", 2000, beta("DAX", 0.5))), TODAY);
        assertEquals("Fällt der DAX um 5 %, verlierst du etwa 130 €.", find(risk, Kind.MARKET).sentence());
        assertEquals("Fallen die Aktienmärkte um 5 %, verlierst du etwa 180 €.", find(DepotRisk.of(List.of(share("Alpha", "", 1000, beta("DAX", 1.5)),
                share("Beta", "", 2000, null)), TODAY), Kind.MARKET).sentence(), "without a beta it counts like the market, and the index is not named");
    }

    @Test void aWarrantLosesMoreThanItsShare() {
        DepotPart call = call(1000, 100, beta("DAX", 1));
        BigDecimal at100 = call.situation().priceAt(new BigDecimal("100"), TODAY).orElseThrow(), at95 = call.situation().priceAt(new BigDecimal("95"), TODAY).orElseThrow();
        double lost = 1000 * (1 - at95.doubleValue() / at100.doubleValue());
        assertTrue(lost > 50, "more than the share would");
        assertEquals("Fällt der DAX um 5 %, verlierst du etwa " + DepotRisk.round(lost) + ".", find(DepotRisk.of(List.of(call), TODAY), Kind.MARKET).sentence());
    }

    @Test void tooMuchInOnePlaceIsSaidOnce() {
        List<Statement> risk = DepotRisk.of(List.of(share("Alpha", "Halbleiter", 1000, null), share("Beta", "Halbleiter", 1000, null), share("Gamma", "Banken", 2000, null),
                share("Delta", "Energie", 1900, null), share("Epsilon", "Handel", 2000, null)), TODAY);
        assertNull(find(risk, Kind.INDUSTRY));
        assertEquals("Ein Viertel deines Depots hängt an Gamma.", find(risk, Kind.ONE).sentence());
        risk = DepotRisk.of(List.of(share("Alpha", "Halbleiter", 1000, null), call(1000, 100, null), share("Beta", "Halbleiter", 1000, null), share("Gamma", "Banken", 1500, null)), TODAY);
        assertEquals("67 % steckt in der Branche Halbleiter.".replace("67 %", "Zwei Drittel"), find(risk, Kind.INDUSTRY).sentence());
        assertEquals("44 % deines Depots hängt an Alpha.", find(risk, Kind.ONE).sentence(), "share and warrant count together");
        assertEquals("22 % steckt in Papieren, die wertlos werden können.", find(risk, Kind.LEVERAGED).sentence());
        assertEquals("Dein ganzes Depot hängt an Gamma.", find(DepotRisk.of(List.of(share("Gamma", "Banken", 100, null)), TODAY), Kind.ONE).sentence());
    }

    @Test void whatEndsSoonIsNamed() {
        assertEquals("Call Alpha läuft in 9 Tagen aus.", find(DepotRisk.of(List.of(call(100, 9, null)), TODAY), Kind.ENDING).sentence());
        assertEquals("Zwei Papiere laufen bald aus, das erste in drei Wochen.", find(DepotRisk.of(List.of(call(100, 28, null), call(100, 21, null)), TODAY), Kind.ENDING).sentence());
        assertNull(find(DepotRisk.of(List.of(call(100, 60, null)), TODAY), Kind.ENDING));
        assertTrue(DepotRisk.of(List.of(), TODAY).isEmpty());
    }

    @Test void warrantsStandWithTheirShare() {
        List<DepotPart> parts = List.of(share("Gamma", "Banken", 500, null), share("Alpha", "Halbleiter", 300, null), call(700, 100, null));
        DepotSplit.Group alpha = DepotSplit.by(DepotSplit.Aspect.BEHIND, parts).getFirst();
        assertEquals("Alpha", alpha.name());
        assertEquals(2, alpha.holdings());
        assertEquals(66.7, alpha.share(), 0.1);
        assertNull(alpha.profit(), "the warrant does not know its cost");
        assertEquals(10.0, alpha.gained());
        assertEquals(List.of("Aktien", "Optionsscheine"), DepotSplit.by(DepotSplit.Aspect.KIND, parts).stream().map(DepotSplit.Group::name).toList());
    }

    @Test void moneyPaidInIsNoGain() {
        LocalDate day = LocalDate.of(2026, 3, 2);
        TreeMap<LocalDate, Double> index = new TreeMap<>(java.util.Map.of(day, 100.0, day.plusDays(1), 102.0));
        List<DepotCourse.Day> days = List.of(new DepotCourse.Day(day, 1000, 5.0, "a"), new DepotCourse.Day(day.plusDays(1), 2020, 20.0, "b"),
                new DepotCourse.Day(day.plusDays(4), 2222, 0.0, "b"), new DepotCourse.Day(day.plusDays(8), 9000, null, "c"));
        List<DepotCourse.Point> points = DepotCourse.of(days, index, one -> one.minusDays(1));
        assertEquals(0, points.get(0).depot());
        assertEquals(1, points.get(1).depot(), 1e-9, "bought for 1000, gained 20 on 2000");
        assertEquals(2, points.get(1).index(), 1e-9);
        assertEquals((1.01 * 1.1 - 1) * 100, points.get(2).depot(), 1e-9, "the same pieces after days without the program");
        assertEquals(points.get(2).depot(), points.get(3).depot(), 1e-9, "other pieces after a gap: nothing is claimed");
        assertEquals(2, DepotCourse.with(days.subList(0, 2), new DepotCourse.Day(day.plusDays(1), 1, null, "")).size());
    }
}
