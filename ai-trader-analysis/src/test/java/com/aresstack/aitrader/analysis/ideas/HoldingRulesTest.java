package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.HeldProduct;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.PositionAdvice.Action;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    /** The wide picture says the same of the share itself in other words, but of the whole market it knows more. */
    @Test void onlyWhatIsNewIsAddedToTheAdvice() {
        var trend = new IdeaReason(ChartPicture.ID, ReasonOrigin.CHART,
                "Langfristig geht es aufwärts: Der Kurs steht über seinem steigenden 200-Tage-Schnitt von 90,00 €.", "Tageskurse", 8);
        var market = new IdeaReason(ChartPicture.ID, ReasonOrigin.CHART,
                "Der ganze Markt fällt: Der Demo-Index steht unter seinem fallenden 200-Tage-Schnitt.", "Demo-Index", 8);
        var news = new IdeaReason("news", ReasonOrigin.NEWS, "Gute Nachricht", "Demo-Agentur", 8);

        assertTrue(new HoldingRules().says(trend));
        assertFalse(new HoldingRules().says(market));
        assertFalse(new HoldingRules().says(news));
    }

    @Test void aStopThatStayedBehindIsRaised() {
        PositionAdvice advice = advise(held(20.0, 80.0, null), rising());
        assertEquals(Action.TRAIL_STOP, advice.action());
        assertTrue(advice.stop().doubleValue() > 95 && advice.stop().doubleValue() < 99.5, "Stopp " + advice.stop());
        assertTrue(advice.sentence().startsWith("Dein Stopp kann von 80,00 € auf "), advice.sentence());
        assertTrue(advice.sentence().endsWith(" mit, drei übliche Tagesschwankungen unter dem Hoch von 101,30 €."), advice.sentence());
    }

    @Test void theStopStaysBelowThePriceOfThisMoment() {
        List<DailyBar> bars = rising();
        double close = bars.getLast().close().doubleValue();
        PositionAdvice calm = advise(held(20.0, 80.0, null), bars);
        // The daily prices know nothing yet of today's fall.
        for (double now : new double[] {close * 0.995, close * 0.98, close * 0.953}) {
            PositionAdvice advice = advise(held(20.0, 80.0, null).at(BigDecimal.valueOf(now)), bars);
            assertEquals(0, BigDecimal.valueOf(now).compareTo(advice.price()));
            if (advice.stop() == null) continue;
            assertTrue(advice.stop().doubleValue() < now && advice.stop().compareTo(calm.stop()) <= 0, now + " -> " + advice);
        }
        PositionAdvice fallen = advise(held(20.0, 80.0, null).at(BigDecimal.valueOf(close * 0.98)), bars);
        assertTrue(fallen.sentence().endsWith(" mit, eine übliche Tagesschwankung unter dem Kurs von 98,00 €."), fallen.sentence());
        // A price of quite another size belongs to something else, e.g. to the share before a split.
        assertEquals(calm.stop(), advise(held(20.0, 80.0, null).at(BigDecimal.valueOf(close * 2)), bars).stop());
    }

    @Test void theOwnStopIsHeldAgainstThePriceOfThisMoment() {
        PositionAdvice advice = advise(held(-2.0, 98.4, null).at(new BigDecimal("98.10")), rising());
        assertEquals(Action.EXIT, advice.action());
        assertEquals("Dein Stopp von 98,40 € ist unterschritten.", advice.sentence());
    }

    @Test void withoutAStopOneIsNamed() {
        PositionAdvice advice = advise(held(20.0, null, null), rising());
        assertEquals(Action.TRAIL_STOP, advice.action());
        assertTrue(advice.sentence().startsWith("Hier ist kein Stopp bekannt. Sinnvoll sind "), advice.sentence());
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
        assertTrue(advise(young, bars).sentence().endsWith(" seit dem Kauf."), advise(young, bars).sentence());
    }

    @Test void aDerivativeIsJudgedByItsUnderlying() {
        HeldPosition warrant = new HeldPosition(Prices.SHARE, "DEMO-Call 100", BigDecimal.TEN, 30.0, null, null, null, true, "");
        PositionAdvice advice = advise(warrant, rising());
        assertTrue(advice.reasons().getFirst().text().startsWith("Die Aktie steht über"));
        assertTrue(advice.sentence().contains(" bei der Aktie, drei übliche Tagesschwankungen unter dem Hoch von "), advice.sentence());
    }

    private static HeldPosition warrant(Double stop, HeldProduct needs) {
        return new HeldPosition(Prices.SHARE, "DEMO-Schein", BigDecimal.TEN, 5.0, stop == null ? null : BigDecimal.valueOf(stop), null, null, true, "", needs, null);
    }

    private static HeldProduct needs(boolean rising, long days, Double lossPerDay, Double breakEven, Double strike, Double knockOut) {
        return new HeldProduct(rising, "der Schein", LocalDate.of(2026, 1, 1), days, lossPerDay, breakEven, strike, knockOut, false, "Satz über den Schein.");
    }

    @Test void aWarrantThatCannotGetThereAnyMoreIsSold() {
        PositionAdvice advice = advise(warrant(98.4, needs(true, 40, 1.4, 30.0, 25.0, null)), rising());
        assertEquals(Action.EXIT, advice.action());
        assertTrue(advice.sentence().startsWith("In den 40 Tagen, die bleiben, müsste die Aktie noch 30,0 % steigen, üblich sind in dieser Zeit etwa "), advice.sentence());
    }

    @Test void theLastMonthOutOfTheMoneyIsNotSatOut() {
        PositionAdvice advice = advise(warrant(98.4, needs(true, 21, 2.0, 4.0, 3.0, null)), rising());
        assertEquals(Action.EXIT, advice.action());
        assertEquals("Nur noch 21 Tage, und bis zum Basispreis fehlen der Aktie 3,0 %. Der Zeitwert schmilzt jetzt am schnellsten.", advice.sentence());
    }

    @Test void aGoodShareWithTooLittleTimeAsksForALongerWarrant() {
        PositionAdvice advice = advise(warrant(98.4, needs(true, 38, 0.8, -5.0, -12.0, null)), rising());
        assertEquals(Action.SWITCH, advice.action());
        assertTrue(advice.sentence().contains("läuft nur noch 38 Tage und verliert täglich 0,8 %"), advice.sentence());
        assertTrue(advice.reasons().stream().anyMatch(one -> one.text().equals("Die Aktie darf bis zum letzten Tag noch 5,0 % fallen, bevor du Verlust machst.")));
        assertEquals(Action.LET_RUN, advise(warrant(98.4, needs(true, 200, 0.2, -5.0, -12.0, null)), rising()).action());
    }

    @Test void aCushionThatOneDayUsesUpSpeaksAgainstThePaper() {
        PositionAdvice advice = advise(warrant(98.4, needs(true, 200, 0.2, -0.4, -12.0, null)), rising());
        assertTrue(advice.objections().stream().anyMatch(one -> one.origin() == ReasonOrigin.PRODUCT
                && one.text().equals("Schon 0,4 % Rückgang der Aktie, weniger als an einem üblichen Tag, bringt dich ins Minus.")), advice.objections().toString());
        assertTrue(advice.reasons().stream().noneMatch(one -> one.text().contains("darf bis zum letzten Tag")), advice.reasons().toString());
    }

    @Test void theStopOfAWarrantIsNamedByThePriceOfTheShare() {
        PositionAdvice hit = advise(warrant(101.0, needs(true, 300, 0.1, 4.0, -8.0, null)), rising());
        assertEquals("Dein Stopp, bei der Aktie etwa 101,00 €, ist unterschritten.", hit.sentence());
        PositionAdvice behind = advise(warrant(80.0, needs(true, 300, 0.1, 4.0, -8.0, null)), rising());
        assertTrue(behind.sentence().startsWith("Dein Stopp kann bei der Aktie von 80,00 € auf "), behind.sentence());
    }

    @Test void aKnockOutWithinReachOfOneBadDayIsSold() {
        PositionAdvice advice = advise(warrant(98.4, new HeldProduct(true, "der Schein", null, null, null, null, -0.9, -0.9, false, "")), rising());
        assertEquals(Action.EXIT, advice.action());
        assertTrue(advice.sentence().startsWith("Bis zum Knock-out fehlen der Aktie nur 0,9 %"), advice.sentence());
    }

    @Test void timeThatWorksForTheHolderIsAReasonToStay() {
        PositionAdvice advice = advise(warrant(98.4, needs(true, 30, -0.1, -2.8, -20.0, null)), rising());
        assertEquals(Action.LET_RUN, advice.action());
        assertTrue(advice.reasons().stream().anyMatch(one -> one.text().startsWith("Die Zeit arbeitet für dich")), advice.reasons().toString());
    }

    @Test void aPutIsJudgedTheOtherWayRound() {
        HeldProduct put = needs(false, 200, 0.2, 5.0, 12.0, null);
        PositionAdvice wrong = advise(warrant(null, put), rising());
        assertEquals(Action.EXIT, wrong.action());
        assertTrue(wrong.sentence().startsWith("Die Aktie steigt seit Monaten"), wrong.sentence());
        List<DailyBar> falling = Prices.from(START).to(200, 1).to(150, 200).to(120, 60).bars();
        PositionAdvice right = advise(warrant(null, put), falling);
        assertEquals(Action.TRAIL_STOP, right.action());
        assertTrue(right.stop().doubleValue() > right.price().doubleValue(), "der Stopp liegt über dem Kurs");
        assertTrue(right.reasons().getFirst().text().startsWith("Die Aktie steht unter dem fallenden 200-Tage-Schnitt"));
    }

    @Test void whatIsOverIsSaidAsItIs() {
        HeldProduct over = new HeldProduct(true, "der Schein", null, null, null, null, null, 2.0, true, "Die Aktie hat die Barriere erreicht, der Schein ist verfallen.");
        PositionAdvice advice = advise(warrant(null, over), rising());
        assertEquals(Action.UNKNOWN, advice.action());
        assertEquals("Die Aktie hat die Barriere erreicht, der Schein ist verfallen.", advice.sentence());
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
