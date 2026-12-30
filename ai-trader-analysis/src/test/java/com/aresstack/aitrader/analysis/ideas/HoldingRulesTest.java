package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PositionAdvice.Action;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HoldingRulesTest {
    private static final LocalDate START = LocalDate.of(2024, 1, 2);

    private static HeldPosition held(Double gain, Double stop, Double target) {
        return new HeldPosition(Prices.SHARE, "", BigDecimal.TEN, gain, stop == null ? null : BigDecimal.valueOf(stop),
                target == null ? null : BigDecimal.valueOf(target), null, true, "");
    }

    private static PositionAdvice advise(HeldPosition position, List<DailyBar> bars, IdeaDate... dates) {
        IdeaStock stock = IdeaStock.of(Prices.SHARE, bars, true, bars.getLast().session().atTime(21, 0).toInstant(ZoneOffset.UTC));
        return new HoldingRules().advise(position, Optional.of(stock), List.of(dates));
    }

    /** From 50 to 100 the way prices rise: three days up, two days down. */
    private static List<DailyBar> rising() {
        Prices prices = Prices.from(START).to(50, 1);
        for (int i = 1; i <= 52; i++) prices.to(50 + i * 50 / 52.0 + 0.8, 3).to(50 + i * 50 / 52.0, 2);
        return prices.bars();
    }

    @Test void anIntactTrendMayRunOn() {
        PositionAdvice advice = advise(held(20.0, 98.4, null), rising());
        assertEquals(Action.LET_RUN, advice.action(), advice.toString());
        assertTrue(advice.sentence().startsWith("Der Aufwärtstrend ist intakt, bis zum Stopp sind es 1,6 %"), advice.sentence());
        assertTrue(advice.reasons().getFirst().text().startsWith("Die Aktie steht über dem steigenden 200-Tage-Schnitt"));
    }

    @Test void aStopThatStayedBehindIsRaised() {
        PositionAdvice advice = advise(held(20.0, 80.0, null), rising());
        assertEquals(Action.TRAIL_STOP, advice.action());
        assertTrue(advice.stop().doubleValue() > 95 && advice.stop().doubleValue() < 99.5, "Stopp " + advice.stop());
        assertTrue(advice.sentence().startsWith("Der Kurs ist gestiegen, der Stopp kann von 80,00 € auf "), advice.sentence());
    }

    @Test void withoutAStopOneIsNamed() {
        PositionAdvice advice = advise(held(20.0, null, null), rising());
        assertEquals(Action.TRAIL_STOP, advice.action());
        assertTrue(advice.sentence().startsWith("Hier ist kein Stopp bekannt. "), advice.sentence());
        assertTrue(advice.stopDistance().orElseThrow() > 0);
    }

    @Test void theOwnStopAndTheOwnTargetComeFirst() {
        assertEquals("Dein Stopp von 101,00 € ist unterschritten.", advise(held(-2.0, 101.0, null), rising()).sentence());
        PositionAdvice reached = advise(held(30.0, 90.0, 99.0), rising());
        assertEquals(Action.TAKE_PARTIAL, reached.action());
        assertEquals("Dein Ziel von 99,00 € ist erreicht.", reached.sentence());
    }

    @Test void aFallFarBeyondTheUsualMovementIsAReasonToLeave() {
        PositionAdvice advice = advise(held(5.0, null, null), Prices.from(START).to(50, 1).to(100, 260).to(86, 8).bars());
        assertEquals(Action.EXIT, advice.action());
        assertTrue(advice.sentence().startsWith("Die Aktie ist vom Hoch bei 100,50 € um 14,4 % gefallen"), advice.sentence());
    }

    @Test void aLongDownwardTrendIsAReasonToLeave() {
        PositionAdvice advice = advise(held(-20.0, null, null), Prices.from(START).to(200, 1).to(190, 200).to(180, 60).bars());
        assertEquals(Action.EXIT, advice.action(), advice.sentence());
    }

    @Test void whatRanHotIsPartlyCashedIn() {
        List<DailyBar> hot = Prices.from(START).to(50, 1).to(80, 240).to(120, 15).bars();
        assertEquals(Action.TAKE_PARTIAL, advise(held(40.0, 60.0, null), hot).action());
        assertEquals(Action.TRAIL_STOP, advise(held(3.0, 60.0, null), hot).action(), "ohne Gewinn gibt es nichts zu sichern");
    }

    @Test void onlyTheHighSinceThePurchaseCounts() {
        List<DailyBar> bars = Prices.from(START).to(50, 1).to(100, 260).to(91, 5).to(92.5, 6).bars();
        LocalDate bought = bars.get(bars.size() - 5).session();
        HeldPosition young = new HeldPosition(Prices.SHARE, "", BigDecimal.TEN, 1.0, null, null, bought, false, "");
        assertEquals(Action.EXIT, advise(held(1.0, null, null), bars).action());
        assertEquals(Action.TRAIL_STOP, advise(young, bars).action());
    }

    @Test void aDerivativeIsJudgedByItsUnderlying() {
        HeldPosition warrant = new HeldPosition(Prices.SHARE, "DEMO-Call 100", BigDecimal.TEN, 30.0, null, null, null, true, "");
        assertTrue(advise(warrant, rising()).reasons().getFirst().text().startsWith("Der Basiswert steht über"));
    }

    @Test void anUpcomingReportIsNamed() {
        List<DailyBar> bars = rising();
        IdeaDate report = new IdeaDate(bars.getLast().session().plusDays(3), "Quartalszahlen", true);
        PositionAdvice advice = advise(held(20.0, 98.4, null), bars, report);
        assertTrue(advice.objections().stream().anyMatch(one -> one.text().startsWith("Quartalszahlen in 3 Tagen")), advice.objections().toString());
    }

    @Test void withoutPricesNothingIsSaid() {
        PositionAdvice advice = new HoldingRules().advise(held(1.0, null, null), Optional.empty(), List.of());
        assertEquals(Action.UNKNOWN, advice.action());
        assertNull(advice.price());
    }
}
