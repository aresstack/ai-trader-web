package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.replay.ReplayResult.Ending;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.aresstack.aitrader.domain.replay.Courses.MOMENT;
import static com.aresstack.aitrader.domain.replay.Courses.after;
import static com.aresstack.aitrader.domain.replay.Courses.closing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplaySessionTest {
    private static final ReplayCosts FREE = new ReplayCosts(1_000, 0, 0, 0, 0);

    private static ReplaySession trade(ReplayCourse course) {
        return new ReplaySession(ReplayCase.trade(ReplayExercise.FALLING_KNIFE, course, MOMENT), FREE);
    }

    private static double[][] days(double[]... first) {
        double[][] days = new double[41][];
        for (int i = 0; i < days.length; i++) days[i] = i < first.length ? first[i] : new double[] {50, 50.2, 49.8, 50};
        return days;
    }

    @Test void showsPricesConvertedAndNothingThatIsStillToCome() {
        ReplaySession session = trade(closing(55, 60, 65.4321));
        ReplaySnapshot seen = session.snapshot();
        assertEquals(100, seen.now().close(), 1e-9);
        assertEquals(0, seen.bars().get(seen.bars().size() - 1).day());
        assertNull(seen.reveal());
        String everything = seen.toString();
        assertFalse(everything.contains("Geheime"), "the name");
        assertFalse(everything.contains("2019"), "a date");
        session.next();
        seen = session.snapshot();
        assertEquals(110, seen.now().close(), 1e-9);
        assertEquals(1, seen.bars().get(seen.bars().size() - 1).day());
        assertFalse(seen.toString().contains("130.86"), "the close after next");
        assertFalse(seen.toString().contains("Geheime") || seen.toString().contains("2019"));
    }

    @Test void revealsNameAndDatesOnceItIsOver() {
        ReplaySession session = trade(closing(55, 60));
        session.moveTarget(150);
        session.buy();
        session.next();
        session.sell();
        ReplaySnapshot seen = session.snapshot();
        assertTrue(seen.over());
        assertEquals("Geheime Werke AG", seen.reveal().name());
        assertEquals(Courses.FIRST.plusDays(MOMENT), seen.reveal().days().get(seen.first(0)));
        assertEquals(seen.bars().size(), seen.reveal().days().size());
        assertEquals(40, seen.bars().get(seen.bars().size() - 1).day());
        assertEquals(50, seen.reveal().price(), 1e-9);
        ReplayResult result = seen.reveal().result();
        assertEquals(Ending.SOLD, result.ending());
        assertEquals(10, result.percent(), 1e-9);
        assertEquals(20, result.held(), 1e-9);
        assertTrue(result.right());
        assertEquals(1, result.holdingDays());
    }

    @Test void aStopSellsAtItsPriceAndAtTheOpenWhenTheDayBeginsBelowIt() {
        ReplaySession session = trade(after(days(new double[] {50, 50.5, 45, 49})));
        session.moveStop(94);
        session.buy();
        session.next();
        assertEquals(94, session.reveal().result().exit(), 1e-9);
        assertEquals(Ending.STOPPED, session.reveal().result().ending());
        assertEquals(-1, session.reveal().result().risk(), 1e-9);

        session = trade(after(days(new double[] {44, 46, 43, 45})));
        session.moveStop(94);
        session.buy();
        session.next();
        assertEquals(88, session.reveal().result().exit(), 1e-9);
        assertEquals(-2, session.reveal().result().risk(), 1e-9);
    }

    @Test void aTargetSellsAtItsPriceOrTheBetterOpen() {
        ReplaySession session = trade(after(days(new double[] {51, 58, 50.5, 57})));
        session.moveTarget(110);
        session.buy();
        session.next();
        assertEquals(Ending.TARGET, session.reveal().result().ending());
        assertEquals(110, session.reveal().result().exit(), 1e-9);

        session = trade(after(days(new double[] {57, 58, 56, 57})));
        session.moveTarget(110);
        session.buy();
        session.next();
        assertEquals(114, session.reveal().result().exit(), 1e-9);
    }

    @Test void aDayThatTouchesBothLinesCountsAsStopped() {
        ReplaySession session = trade(after(days(new double[] {50, 58, 45, 50})));
        session.moveStop(95);
        session.moveTarget(110);
        session.buy();
        session.next();
        assertEquals(Ending.STOPPED, session.reveal().result().ending());
    }

    @Test void leavingAShareAloneIsRightWhenHoldingItWouldHaveMadeNothing() {
        ReplaySession falls = trade(closing(48, 45, 40));
        falls.skip();
        assertTrue(falls.reveal().result().right());
        assertEquals(-20, falls.reveal().result().held(), 1e-9);
        assertEquals(0, falls.reveal().result().percent());
        assertTrue(falls.reveal().remarks().get(1).startsWith("Liegen lassen war richtig"));

        ReplaySession rises = trade(closing(52, 55, 60));
        rises.skip();
        assertFalse(rises.reveal().result().right());
        assertTrue(rises.reveal().remarks().get(1).contains("20 %"));
    }

    @Test void feesDecideASmallGain() {
        ReplayCosts costs = new ReplayCosts(1_000, 0, 0, 10, 10);
        ReplaySession session = new ReplaySession(ReplayCase.trade(ReplayExercise.BREAKOUT, closing(50.5), MOMENT, 49), costs);
        session.buy();
        session.next();
        session.sell();
        assertEquals(-1, session.reveal().result().percent(), 1e-9);
        assertFalse(session.reveal().result().right());
    }

    @Test void theProposalsFollowThePriceUntilTheUserMovesALine() {
        ReplaySession session = trade(closing(55, 60, 45));
        double first = session.snapshot().stop();
        assertTrue(first < 100 && session.snapshot().target() > 100);
        session.next();
        assertTrue(session.snapshot().stop() > first);
        session.moveStop(101);
        session.next();
        assertEquals(101, session.snapshot().stop(), 1e-9);
        session.next();
        assertTrue(session.snapshot().stop() < 90, "a stop above the price would sell at once");
    }

    @Test void waitingUntilTheLastDayEndsTheCaseWithoutAPurchase() {
        ReplaySession session = trade(closing(51));
        for (int day = 1; day <= 40; day++) assertTrue(session.next());
        assertFalse(session.next());
        assertEquals(Ending.LEFT, session.reveal().result().ending());
        assertEquals(40, session.reveal().result().exitDay());
    }

    @Test void theExerciseOnStopsRunsThroughByItself() {
        ReplaySession session = new ReplaySession(ReplayCase.trade(ReplayExercise.STOP, closing(49, 48, 52, 55), MOMENT), FREE);
        assertEquals(90, session.snapshot().stop(), 1e-9);
        assertTrue(Double.isNaN(session.snapshot().target()));
        assertFalse(session.next(), "only the purchase starts the time");
        session.moveStop(95);
        session.buy();
        assertTrue(session.over());
        assertEquals(Ending.LAST_DAY, session.reveal().result().ending());
        assertEquals(10, session.reveal().result().percent(), 1e-9);
        assertEquals(2, session.reveal().remarks().size());
    }

    @Test void aStopTooFarAwayIsWrongWhenItSavesNothing() {
        assertTrue(ReplaySession.stopRight(true, 95, 80, -5, 2));
        assertFalse(ReplaySession.stopRight(true, 95, 105, -5, 0.5));
        assertFalse(ReplaySession.stopRight(false, 88, 88, -12, 8));
        assertTrue(ReplaySession.stopRight(false, 97, 97, -3, 2));
    }

    @Test void sellingBeginsWithAShareInProfitAndNoticesALoweredStop() {
        ReplayCourse course = after(rising());
        ReplaySession session = new ReplaySession(ReplayCase.holding(course, MOMENT, MOMENT + 10), FREE);
        ReplaySnapshot seen = session.snapshot();
        assertEquals(ReplaySession.Phase.HOLDING, seen.phase());
        assertEquals(-10, seen.position().day());
        assertTrue(seen.position().percent() > 0);
        double stop = seen.stop();
        session.moveStop(stop + 2);
        session.next();
        session.moveStop(stop);
        session.next();
        session.sell();
        assertTrue(session.reveal().result().stopLowered());
        assertEquals(12, session.reveal().result().holdingDays());
    }

    private static double[][] rising() {
        double[][] days = new double[60][];
        for (int i = 0; i < days.length; i++) days[i] = new double[] {50 + i * 0.5, 51 + i * 0.5, 49.8 + i * 0.5, 50.5 + i * 0.5};
        return days;
    }

    @Test void aQuestionTakesOneOfItsAnswers() {
        List<ReplayChoice> choices = List.of(new ReplayChoice("a", "Eins"), new ReplayChoice("b", "Zwei"));
        ReplaySession session = new ReplaySession(ReplayCase.question(ReplayExercise.TREND, closing(55), MOMENT, 60, choices, "b", "Zwei, weil es so ist.", 1), FREE);
        session.buy();
        session.answer("c");
        assertEquals(ReplaySession.Phase.ASKING, session.phase());
        session.answer("a");
        assertTrue(session.over());
        assertFalse(session.reveal().result().right());
        assertEquals(0.5, session.reveal().result().chanceRight());
        assertEquals("Zwei", session.reveal().answer().label());
        assertEquals(List.of("Zwei, weil es so ist.", "Danach lief der Trend weiter: +10 % in 25 Tagen."), session.reveal().remarks());
    }

    @Test void bigDaysAreEventsAndQuietOnesAreNot() {
        ReplaySession session = trade(after(days(new double[] {50, 50.4, 49.7, 49.9}, new double[] {49.9, 54.2, 49.8, 53.9})));
        session.next();
        assertEquals("", session.snapshot().event());
        session.next();
        assertEquals("Starker Tag: +8,0 %", session.snapshot().event());
    }

    @Test void tellsInWordsHowTheDecisionWas() {
        ReplaySession session = trade(closing(55, 60));
        session.moveTarget(150);
        session.buy();
        session.next();
        session.sell();
        assertEquals("Gut gekauft", session.reveal().verdict());
        session = trade(closing(55, 60));
        session.skip();
        assertEquals("Chance verpasst", session.reveal().verdict());
        session = trade(closing(45, 40));
        session.skip();
        assertEquals("Richtig ausgelassen", session.reveal().verdict());
        assertEquals("Der Stopp griff zu früh", stoppedTooEarly().verdict());
    }

    /** Down to the stop on the first day, far above the purchase on the last. */
    private static ReplayReveal stoppedTooEarly() {
        double[][] days = new double[41][];
        days[0] = new double[] {50, 50.2, 40, 41};
        for (int i = 1; i < days.length; i++) days[i] = new double[] {60, 60.2, 59.8, 60};
        ReplaySession session = new ReplaySession(ReplayCase.trade(ReplayExercise.STOP, after(days), MOMENT), FREE);
        session.moveStop(90);
        session.buy();
        return session.reveal();
    }

    @Test void whatIsAtStakeFollowsTheLines() {
        ReplaySession session = new ReplaySession(ReplayCase.trade(ReplayExercise.FALLING_KNIFE, closing(50), MOMENT), FREE);
        session.moveStop(95);
        session.moveTarget(110);
        ReplaySnapshot.Stake stake = session.snapshot().stake();
        assertEquals(-5, stake.atStop(), 1e-9);
        assertEquals(10, stake.atTarget(), 1e-9);
        assertEquals(2, stake.reward(), 1e-9);
        assertEquals(-50, stake.euros(stake.atStop()), 1e-9);
        ReplaySession question = new ReplaySession(ReplayCase.question(ReplayExercise.TREND, closing(50), MOMENT, 60,
                List.of(new ReplayChoice("auf", "Aufwärts"), new ReplayChoice("ab", "Abwärts")), "auf", "", 1), FREE);
        assertNull(question.snapshot().stake(), "nothing is bought there");
    }
}
