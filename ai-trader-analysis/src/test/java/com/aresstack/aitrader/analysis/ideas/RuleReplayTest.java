package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.domain.evidence.TypicalWarrant;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleReplayTest {
    private static final LocalDate START = LocalDate.of(2024, 1, 2);

    private static Signal signal(int index, double stop, double target) {
        return new Signal(index, stop, target, Horizon.WEEKS, index, null);
    }

    /** Cases of which only the share is known. */
    private static Cases cases(double usual, int hits, int[] days, float... results) {
        float[] unknown = new float[results.length];
        Arrays.fill(unknown, Float.NaN);
        return new Cases(days, results, unknown, hits, new Cases.Usual(usual, Double.NaN, Double.NaN));
    }

    @Test void aCaseIsBoughtAtTheNextOpeningPrice() {
        Course course = Course.of(Prices.from(START).to(100, 30).day(102, 103, 101, 103, 1).day(104, 113, 103, 112, 1).to(112, 3).bars());

        Cases cases = RuleReplay.of(course, List.of(signal(29, 95, 111)));

        assertEquals(1, cases.count());
        assertEquals(1, cases.hits());
        assertEquals((111 / 102.0 - 1) * 100 - 0.5, cases.results()[0], 1e-4);
        assertEquals(course.day(29).toEpochDay(), cases.days()[0]);
    }

    @Test void whatRunsOverTheStopIsSoldAtTheOpeningPrice() {
        Course course = Course.of(Prices.from(START).to(100, 30).day(100, 101, 99, 100, 1).day(90, 91, 89, 90, 1).to(90, 3).bars());
        Cases cases = RuleReplay.of(course, List.of(signal(29, 95, 111)));

        assertEquals(0, cases.hits());
        assertEquals(-10.5, cases.results()[0], 1e-4);
    }

    @Test void aSecondSignalWhileTheFirstRunsIsNoCase() {
        Course course = Course.of(Prices.from(START).to(100, 30).to(104, 10).to(112, 10).to(112, 40).bars());
        assertEquals(1, RuleReplay.of(course, List.of(signal(29, 95, 111), signal(33, 95, 112), signal(36, 95, 113))).count());
    }

    @Test void aSignalWithoutEnoughChanceWasNeverAnIdea() {
        Course course = Course.of(Prices.from(START).to(100, 30).to(112, 10).bars());
        assertEquals(0, RuleReplay.of(course, List.of(signal(29, 95, 109))).count(), "nur 1,8-mal das Risiko");
    }

    @Test void whatStillRunsIsNotCounted() {
        Course course = Course.of(Prices.from(START).to(100, 30).to(103, 5).bars());
        assertEquals(0, RuleReplay.of(course, List.of(signal(29, 95, 111))).count());
    }

    @Test void afterTheHoldingTimeItEndsAtTheClose() {
        Course course = Course.of(Prices.from(START).to(100, 30).to(103, 40).bars());
        Cases cases = RuleReplay.of(course, List.of(signal(29, 95, 111)));
        assertEquals(0, cases.hits());
        assertEquals((course.close[59] / course.open[30] - 1) * 100 - 0.5, cases.results()[0], 1e-4);
    }

    /** Without the comparison every rule looks clever while prices rise. */
    @Test void inARisingMarketTheUsualIsHighToo() {
        Course course = Course.of(Prices.from(START).to(50, 1).to(150, 600).bars());
        double usual = RuleReplay.usual(course, 2, 4, 30).mean();
        assertTrue(usual > 0, "üblich " + usual);
        assertTrue(Double.isNaN(RuleReplay.usual(Course.of(Prices.from(START).to(100, 80).bars()), 2, 4, 30).mean()), "zu kurz für einen Vergleich");
    }

    @Test void everyCaseIsAlsoReckonedWithAWarrant() {
        Course course = Course.of(Prices.from(START).to(90, 10).to(100, 50).to(97, 10).day(98, 99, 97, 98, 1).day(100, 107, 99, 106, 1).to(106, 3).bars());

        Cases cases = RuleReplay.of(course, List.of(signal(69, 93, 106)));

        assertEquals(1, cases.hits());
        double move = (106 / 98.0 - 1) * 100;
        assertEquals(new TypicalWarrant(30).result(move, course.expected[69], course.expected[71], 2), cases.warrants()[0], 1e-3);
        assertTrue(cases.warrants()[0] > 3 * cases.results()[0], "several times what the share brought: " + cases.warrants()[0]);
        assertTrue(Float.isNaN(RuleReplay.of(Course.of(Prices.from(START).to(100, 30).to(112, 3).bars()), List.of(signal(29, 95, 111))).warrants()[0]),
                "after thirty days nobody knows how much it will fluctuate");
    }

    /** Prices that go sideways: the share costs its fees, the warrant loses its time value. */
    @Test void onAnyDayAWarrantLosesWhatTheWaitingCosts() {
        Cases.Usual usual = RuleReplay.usual(Course.of(Prices.random(3, 1500, START)), 2, 4, 30);
        assertTrue(usual.warrant() < 40 && usual.warrant() > -40, usual.toString());
        assertTrue(usual.gains() > 10 && usual.gains() < 70, usual.toString());
        Cases.Usual still = RuleReplay.usual(Course.of(Prices.from(START).to(100, 1500).bars()), 2, 4, 30);
        assertEquals(-0.5, still.mean(), 1e-9);
        assertTrue(still.warrant() < -10, "a third of its time is gone: " + still.warrant());
        assertEquals(0, still.gains());
    }

    @Test void theResultWithAWarrantIsAddedUpBesideTheShare() {
        int day = (int) LocalDate.of(2025, 1, 15).toEpochDay();
        Tally tally = new Tally();
        tally.add(new Cases(new int[] {day, day + 40, day + 80}, new float[] {1, 1, 1}, new float[] {Float.NaN, 10, -20}, 1, new Cases.Usual(1, -4, 40)));
        tally.add(new Cases(new int[] {day}, new float[] {1}, new float[] {25}, 0, new Cases.Usual(5, -10, 30)));
        tally.add(new Cases(new int[] {day}, new float[] {1}, new float[] {99}, 0, Cases.Usual.UNKNOWN));

        WarrantOutcome warrant = tally.record("x").warrant();

        assertEquals(3, warrant.cases(), "only what could be reckoned, and what has a yardstick");
        assertEquals(5, warrant.mean(), 1e-9);
        assertEquals(200 / 3.0, warrant.gains(), 1e-9);
        assertEquals(-6, warrant.usualMean(), 1e-9);
        assertEquals(110 / 3.0, warrant.usualGains(), 1e-9);
        assertTrue(tally.record("x").withWarrant().isEmpty(), "three cases say nothing");
    }

    @Test void manyCasesOnOneDayAreOneObservation() {
        int january = (int) LocalDate.of(2025, 1, 15).toEpochDay();
        Tally sameMonth = new Tally(), spread = new Tally();
        for (int i = 0; i < 40; i++) {
            float result = i % 2 == 0 ? 3 : 1;
            sameMonth.add(cases(0.5, 0, new int[] {january + i % 2 * 40}, result));
            spread.add(cases(0.5, 0, new int[] {january + i * 31}, result));
        }
        TrackRecord crowded = sameMonth.record("x"), wide = spread.record("x");
        assertEquals(2, crowded.mean(), 1e-6);
        assertEquals(2, wide.mean(), 1e-6);
        assertEquals(40, crowded.cases());
        assertEquals(0.5, crowded.usual(), 1e-9);
        assertTrue(crowded.error() > 4 * wide.error(), crowded.error() + " gegen " + wide.error());
        assertTrue(wide.proven());
        assertFalse(crowded.proven());
        assertNull(new Tally().record("x"));
    }

    @Test void theUsualCountsAsOftenAsTheRuleWasUsed() {
        int day = (int) LocalDate.of(2025, 1, 15).toEpochDay();
        Tally tally = new Tally();
        tally.add(cases(1, 1, new int[] {day, day + 40, day + 80}, 1, 1, 1));
        tally.add(cases(5, 0, new int[] {day}, 1));
        tally.add(cases(Double.NaN, 0, new int[] {day}, 1));
        assertEquals(2, tally.record("x").usual(), 1e-9);
        assertEquals(3, tally.record("x").securities());
    }
}
