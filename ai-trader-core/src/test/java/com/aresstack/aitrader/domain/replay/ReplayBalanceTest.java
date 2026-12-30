package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.replay.ReplayResult.Ending;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayBalanceTest {
    private static ReplayRecord bought(double percent, int days, Ending ending, double afterwards) {
        double exit = 100 + percent;
        return new ReplayRecord(ReplayExercise.FALLING_KNIFE, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST,
                new ReplayResult(ending, percent, percent / 8, 0, 100, days, exit, 3, 0.5, percent > 0, 0.5, Math.max(0, percent), afterwards, 2, false));
    }

    private static ReplayRecord left(double held) {
        return new ReplayRecord(ReplayExercise.BREAKOUT, 1, Instant.EPOCH, "DEMO", "Demo", Courses.FIRST,
                new ReplayResult(Ending.LEFT, 0, Double.NaN, 0, Double.NaN, 0, Double.NaN, held, 0.5, held <= 0, 0.5, 0, held, Double.NaN, false));
    }

    @Test void nothingPlayedSaysNothing() {
        ReplayBalance balance = ReplayBalance.of(List.of());
        assertEquals(0, balance.cases());
        assertTrue(balance.strength().isEmpty() && balance.weakness().isEmpty());
    }

    @Test void winnersSoldEarlyAndLosersKeptAreTheWeakness() {
        List<ReplayRecord> records = new ArrayList<>();
        for (int i = 0; i < 5; i++) records.add(bought(4, 4, Ending.SOLD, 0.5));
        for (int i = 0; i < 5; i++) records.add(bought(-6, 11, Ending.SOLD, -0.5));
        ReplayBalance balance = ReplayBalance.of(records);
        assertEquals("Du verkaufst Gewinner im Schnitt nach 4 Tagen, Verlierer erst nach 11.", balance.weakness().orElseThrow());
        assertEquals(0.5, balance.right(), 1e-9);
        assertEquals(-1, balance.mean(), 1e-9);
        assertEquals(0.5, balance.chance(), 1e-9);
        assertEquals(3, balance.always(), 1e-9);
    }

    @Test void stopsThatSaveMoneyAreAStrengthAndTightOnesAWeakness() {
        List<ReplayRecord> saved = new ArrayList<>(), tight = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            saved.add(bought(-6, 3, Ending.STOPPED, -8));
            tight.add(bought(-3, 1, Ending.STOPPED, 9));
        }
        assertEquals("Deine Stopps sparen dir Geld: Nach 6 von 6 fiel der Kurs weiter.", ReplayBalance.of(saved).strength().orElseThrow());
        assertTrue(ReplayBalance.of(tight).weakness().orElseThrow().startsWith("Deine Stopps sitzen oft zu eng: Nach 6 von 6"));
    }

    @Test void missedChancesAndGoodRestraintAreTold() {
        assertTrue(ReplayBalance.of(List.of(left(12), left(9), left(14), left(-3), left(8))).weakness().orElseThrow()
                .startsWith("Du lässt gute Gelegenheiten aus: 4 von 5"));
        assertEquals("Du lässt die richtigen Aktien liegen: 4 von 5 brachten danach nichts.",
                ReplayBalance.of(List.of(left(-12), left(-9), left(-14), left(3), left(-8))).strength().orElseThrow());
    }

    @Test void theFiguresOfOneExerciseLeaveTheOthersOut() {
        List<ReplayRecord> records = List.of(bought(10, 5, Ending.TARGET, 0), left(-5));
        assertEquals(1, ReplayBalance.of(records, ReplayExercise.BREAKOUT).cases());
        assertEquals(5, ReplayBalance.of(records).mean(), 1e-9);
    }
}
