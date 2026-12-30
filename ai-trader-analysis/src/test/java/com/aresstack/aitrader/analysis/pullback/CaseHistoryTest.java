package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.analysis.pullback.CaseHistory.Query;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import com.aresstack.aitrader.domain.pullback.SimilarCases.Outcome;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CaseHistoryTest {
    private static final int SIZE = 900;

    /** Quiet stocks that each lose 8 % on some days of their own and win it back within ten days. */
    private static List<PriceBars> stocks(int count, int everyDays, double after) {
        List<PriceBars> stocks = new ArrayList<>();
        for (int stock = 0; stock < count; stock++) {
            double[] changes = Invented.changes(SIZE, 0.0004, 0.002, 50 + stock);
            for (int at = 210 + stock * 7; at < SIZE - 12; at += everyDays) {
                changes[at] = -0.08;
                for (int i = 1; i <= 10; i++) changes[at + i] = after;
            }
            stocks.add(PriceBars.of(Invented.bars(100, changes)));
        }
        return stocks;
    }

    private static Decomposer market() {
        return new Decomposer(PriceBars.of(Invented.bars(1000, Invented.changes(SIZE, 0.0003, 0.004, 7))), "Demo-Index");
    }

    @Test void fallsOfTheSameSizeAreCountedOnceWithWhatFollowed() {
        SimilarCases cases = new CaseHistory(stocks(10, 100, 0.0087), market()).find(new Query(PullbackSpan.TODAY, -8, false, null));
        assertTrue(cases.enough(), cases.toString());
        assertEquals(10, cases.stocks());
        assertTrue(cases.count() <= 70 && cases.count() >= 60, "each fall once: " + cases.count());
        Outcome later = cases.after(20).orElseThrow();
        assertTrue(later.mean() > 7 && later.higher() > 0.95, later.toString());
        assertTrue(later.edge() > 5, "next to what the same stocks usually do: " + later);
        assertEquals("Rückgang um 5,6 bis 12 % an einem Tag, nicht vom Markt mitgezogen", cases.basis());
        assertTrue(cases.recovery().enough());
        assertEquals(10, cases.recovery().sessions(), 2);
        assertEquals(1, cases.recovery().share(), 0.05);
        assertTrue(PullbackText.recovery(cases, "Ein Optionsschein").endsWith("Ein Optionsschein sollte deshalb noch mindestens 2 Monate laufen."),
                PullbackText.recovery(cases, "Ein Optionsschein"));
        assertTrue(PullbackText.recovery(cases, "").endsWith("aufgeholt."));
    }

    @Test void whatNeverRecoversIsSaidPlainly() {
        SimilarCases cases = new CaseHistory(stocks(10, 100, -0.002), market()).find(new Query(PullbackSpan.TODAY, -8, false, null));
        Outcome later = cases.after(20).orElseThrow();
        assertTrue(later.edge() < 0, later.toString());
        assertTrue(later.worst() < later.median());
        assertEquals(0, cases.recovery().sessions());
        assertTrue(cases.recovery().months().isEmpty());
        assertTrue(PullbackText.recovery(cases, "Ein Optionsschein").startsWith("Nur "), PullbackText.recovery(cases, "Ein Optionsschein"));
    }

    @Test void aCrashThatHitEverybodyDoesNotOutweighEverythingElse() {
        double[] market = Invented.changes(SIZE, 0.0003, 0.004, 7);
        market[600] = -0.07;
        List<PriceBars> stocks = new ArrayList<>();
        for (int i = 0; i < 30; i++) stocks.add(PriceBars.of(Invented.bars(100, Invented.plus(Invented.changes(SIZE, 0, 0.002, 70 + i), 1, market))));
        Decomposer decomposer = new Decomposer(PriceBars.of(Invented.bars(1000, market)), "Demo-Index");
        SimilarCases cases = new CaseHistory(stocks, decomposer).find(new Query(PullbackSpan.TODAY, -7, true, null));
        assertEquals(CaseHistory.PER_DAY, cases.count());
        assertFalse(cases.enough());
        assertEquals("zu wenige Fälle", PullbackText.brief(cases));
        assertEquals(0, new CaseHistory(stocks, decomposer).find(new Query(PullbackSpan.TODAY, -7, false, null)).count(), "none of them fell on its own");
    }

    @Test void aSmallFallIsNothingToCompare() {
        assertNull(new CaseHistory(stocks(3, 100, 0), market()).find(new Query(PullbackSpan.TODAY, -0.8, false, null)));
    }

    @Test void fallsFromTheYearsHighCountOnceUntilTheNextHigh() {
        double[] changes = Invented.changes(SIZE, 0.001, 0.0005, 3);
        for (int start : new int[] {300, 500, 700}) for (int i = 0; i < 20; i++) changes[start + i] = -0.01;
        List<PriceBars> stocks = List.of(PriceBars.of(Invented.bars(100, changes)));
        SimilarCases cases = new CaseHistory(stocks, market()).find(new Query(PullbackSpan.HIGH, -15, false, null));
        assertEquals(3, cases.count());
        assertEquals("erstmals 15 % unter dem 52-Wochen-Hoch, nicht vom Markt mitgezogen", cases.basis());
    }
}
