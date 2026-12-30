package com.aresstack.aitrader.domain.replay;

import org.junit.jupiter.api.Test;

import static com.aresstack.aitrader.domain.replay.Courses.MOMENT;
import static com.aresstack.aitrader.domain.replay.Courses.closing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayWarrantTest {
    private static final ReplayCosts FREE = new ReplayCosts(1_000, 0, 0, 0, 0);

    /** Bought on the first day and sold after so many days at the last of these closes. */
    private static ReplayReveal played(int days, double... closes) {
        ReplaySession session = new ReplaySession(ReplayCase.trade(ReplayExercise.FALLING_KNIFE, closing(closes), MOMENT), FREE);
        session.moveStop(50);
        session.moveTarget(300);
        session.buy();
        for (int i = 0; i < days; i++) session.next();
        session.sell();
        return session.reveal();
    }

    @Test void isACommonOneCloseToThePriceWithThreeTimesTheTime() {
        ReplayWarrant warrant = played(5, 51, 52).warrant();
        assertEquals(100, warrant.strike(), 1e-9);
        assertEquals(3 * ReplayExercise.FALLING_KNIFE.days(), warrant.days());
        assertEquals(24, warrant.weeks());
        assertEquals(12, warrant.fluctuation(), 1e-9, "a share that hardly moves still costs the least fluctuation there is");
        assertTrue(warrant.leverage() > 5, "with little fluctuation the leverage is high: " + warrant.leverage());
    }

    @Test void movesWithTheShareOnlyMore() {
        ReplayReveal up = played(3, 52), down = played(3, 48);
        assertEquals(4, up.result().percent(), 1e-9);
        assertTrue(up.warrant().percent() > 3 * up.result().percent(), "up " + up.warrant().percent());
        assertTrue(down.warrant().percent() < 3 * down.result().percent(), "down " + down.warrant().percent());
        assertTrue(down.warrant().percent() > -100, "more than the amount is never lost");
    }

    @Test void losesTimeValueAndSpreadWhileTheShareStandsStill() {
        double soon = played(1, 50).warrant().percent(), late = played(39, 50).warrant().percent();
        assertTrue(soon < 0 && soon > -5, "the spread and a day: " + soon);
        assertTrue(late < -10, "eight weeks cost more: " + late);
    }

    @Test void isLeftOutWithoutAPurchase() {
        ReplaySession session = new ReplaySession(ReplayCase.trade(ReplayExercise.FALLING_KNIFE, closing(55, 60), MOMENT), FREE);
        session.skip();
        assertNull(session.reveal().warrant());
    }

    /** The fluctuation of a day is that of the days before it: what comes later must not change the price of the purchase. */
    @Test void knowsNothingOfTheDaysAfterThePurchase() {
        ReplayWarrant quiet = played(1, 50, 50, 50).warrant(), wild = played(1, 50, 70, 30, 80, 25).warrant();
        assertEquals(quiet, wild);
    }
}
