package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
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
        double usual = RuleReplay.usual(course, 2, 4, 30);
        assertTrue(usual > 0, "üblich " + usual);
        assertTrue(Double.isNaN(RuleReplay.usual(Course.of(Prices.from(START).to(100, 80).bars()), 2, 4, 30)), "zu kurz für einen Vergleich");
    }

    @Test void manyCasesOnOneDayAreOneObservation() {
        int january = (int) LocalDate.of(2025, 1, 15).toEpochDay();
        Tally sameMonth = new Tally(), spread = new Tally();
        for (int i = 0; i < 40; i++) {
            float result = i % 2 == 0 ? 3 : 1;
            sameMonth.add(new Cases(new int[] {january + i % 2 * 40}, new float[] {result}, 0, 0.5));
            spread.add(new Cases(new int[] {january + i * 31}, new float[] {result}, 0, 0.5));
        }
        TrackRecord crowded = sameMonth.record("x"), wide = spread.record("x");
        assertEquals(2, crowded.mean(), 1e-6);
        assertEquals(2, wide.mean(), 1e-6);
        assertEquals(40, crowded.cases());
        assertEquals(0.5, crowded.usual(), 1e-9);
        assertTrue(crowded.error() > 4 * wide.error(), crowded.error() + " gegen " + wide.error());
        assertTrue(wide.proven(3));
        assertFalse(crowded.proven());
        assertNull(new Tally().record("x"));
    }

    @Test void theUsualCountsAsOftenAsTheRuleWasUsed() {
        int day = (int) LocalDate.of(2025, 1, 15).toEpochDay();
        Tally tally = new Tally();
        tally.add(new Cases(new int[] {day, day + 40, day + 80}, new float[] {1, 1, 1}, 1, 1));
        tally.add(new Cases(new int[] {day}, new float[] {1}, 0, 5));
        tally.add(new Cases(new int[] {day}, new float[] {1}, 0, Double.NaN));
        assertEquals(2, tally.record("x").usual(), 1e-9);
        assertEquals(3, tally.record("x").securities());
    }
}
