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
        assertEquals(13.2, warrant.fluctuation(), 1e-9, "a share that hardly moves still costs the least fluctuation there is");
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

    /** What stands beside stop and target while the user still thinks: the same amount in the warrant. */
    @Test void tellsBeforehandWhatStopAndTargetWouldMean() {
        ReplaySession session = new ReplaySession(ReplayCase.trade(ReplayExercise.FALLING_KNIFE, closing(51, 52), MOMENT), FREE);
        session.moveStop(95);
        session.moveTarget(110);
        ReplaySnapshot.Stake stake = session.snapshot().stake();
        assertTrue(stake.warrantAt(stake.target()) > 5 * stake.atTarget(), "at the target " + stake.warrantAt(stake.target()));
        assertTrue(stake.warrantAt(stake.stop()) < 5 * stake.atStop() && stake.warrantAt(stake.stop()) > -100, "at the stop " + stake.warrantAt(stake.stop()));
        assertTrue(stake.warrantAt(100) < stake.warrant().percent(), "two weeks later at the same price some time value is gone");
        assertTrue(stake.warrant().swing(1) > 5 && stake.warrant().swing(-1) < -5, "a usual day moves it many times as much");
        assertTrue(Double.isNaN(stake.warrantAt(Double.NaN)));

        session.buy();
        session.next();
        ReplaySnapshot held = session.snapshot();
        assertEquals(2, held.position().percent(), 1e-9);
        assertTrue(held.stake().warrant().percent() > 5 * held.position().percent(), "today " + held.stake().warrant().percent());
        assertEquals(held.stake().warrant().days() - 1, held.stake().warrant().left());
        for (int day = 2; day < 36; day++) session.next();
        assertEquals(5, session.snapshot().stake().ahead(), "not beyond the last day of the case");
        session.sell();
        assertNull(session.snapshot().stake().warrant(), "now the result tells it");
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
