package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.MoveComparison.Verdict;
import com.aresstack.aitrader.application.research.history.DailyBar;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.OptionalDouble;

import static com.aresstack.aitrader.application.briefing.Samples.TODAY;
import static com.aresstack.aitrader.application.briefing.Samples.bars;
import static org.junit.jupiter.api.Assertions.*;

class MoveTest {
    @Test void theLastMoveIsCloseAgainstTheCloseBefore() {
        List<DailyBar> bars = bars(TODAY, 100, 104, 98.8);
        SessionMove move = SessionMove.last(bars).orElseThrow();
        assertEquals(TODAY, move.session());
        assertEquals(TODAY.minusDays(1), move.previous());
        assertEquals(-5, move.percent(), 1e-9);
        assertEquals(4, SessionMove.on(bars, TODAY.minusDays(1)).orElseThrow().percent(), 1e-9);
        assertTrue(SessionMove.on(bars, TODAY.minusDays(20)).isEmpty(), "before the series nothing is known");
        assertTrue(SessionMove.last(List.of()).isEmpty());
    }

    @Test void theUsualMoveLeavesTheDayInQuestionOut() {
        double[] closes = new double[40];
        closes[0] = 100;
        for (int i = 1; i < closes.length; i++) closes[i] = closes[i - 1] * (i % 2 == 0 ? 0.98 : 1.02);
        closes[39] = closes[38] * 0.7;
        assertEquals(2, SessionMove.usual(bars(TODAY, closes)).orElseThrow(), 0.01);
        assertEquals(OptionalDouble.empty(), SessionMove.usual(bars(TODAY, 100, 101, 102)), "three days say nothing about what is usual");
    }

    @Test void aFallWithEverybodyIsTheMarket() {
        assertVerdict(Verdict.WITH_MARKET, "Fällt mit dem ganzen Markt", -2.4, -2.1, -1.8, 1.5);
        assertVerdict(Verdict.WITH_SECTOR, "Fällt mit der Branche", -4.0, -3.4, -0.3, 1.5);
        assertVerdict(Verdict.WITH_MARKET, "Steigt mit dem ganzen Markt", 2.0, null, 1.6, 1.5);
    }

    @Test void aFallOfItsOwnIsSaidSo() {
        assertVerdict(Verdict.ALONE, "Fällt allein", -7.0, -0.2, 0.1, 1.5);
        assertVerdict(Verdict.BEYOND_SECTOR, "Fällt stärker als die Branche", -7.0, -2.5, -0.4, 1.5);
        assertVerdict(Verdict.BEYOND_MARKET, "Steigt stärker als der Markt", 6.0, null, 2.0, 1.5);
        assertVerdict(Verdict.AGAINST, "Fällt gegen den Markt", -3.0, 0.9, 1.1, 1.5);
    }

    @Test void aSmallMoveNeedsNoExplanation() {
        MoveComparison quiet = MoveComparison.of(-0.4, 0.1, 0.6, 1.8);
        assertEquals(Verdict.QUIET, quiet.verdict());
        assertEquals("Bewegt sich kaum", quiet.text());
        assertEquals(Verdict.UNKNOWN, MoveComparison.of(-4, null, null, null).verdict());
        assertEquals("Fällt", MoveComparison.of(-4, null, null, null).text());
    }

    @Test void theSizeIsSaidInOrdinaryDays() {
        assertEquals("dreimal so viel wie üblich", MoveComparison.of(-4.5, 0.0, 0.0, 1.5).size());
        assertEquals("ein üblicher Tag", MoveComparison.of(1.6, 0.0, 0.0, 1.5).size());
        assertEquals("viel mehr als üblich", MoveComparison.of(-12, 0.0, 0.0, 1.5).size());
        assertEquals("", MoveComparison.of(-12, 0.0, 0.0, null).size());
    }

    private static void assertVerdict(Verdict verdict, String text, double own, Double sector, Double market, Double usual) {
        MoveComparison comparison = MoveComparison.of(own, sector, market, usual);
        assertEquals(verdict, comparison.verdict());
        assertEquals(text, comparison.text());
        assertEquals(verdict == Verdict.WITH_MARKET || verdict == Verdict.WITH_SECTOR, comparison.explained());
    }

    @Test void theRangeOfAYearIgnoresOlderPricesAndTakesTheRunningPriceIn() {
        List<DailyBar> bars = List.of(
                new DailyBar(LocalDate.of(2024, 12, 2), null, new BigDecimal("400"), new BigDecimal("5"), new BigDecimal("100"), null),
                new DailyBar(LocalDate.of(2025, 6, 2), null, new BigDecimal("150"), new BigDecimal("120"), new BigDecimal("140"), null),
                new DailyBar(LocalDate.of(2026, 3, 3), null, new BigDecimal("118"), new BigDecimal("100"), new BigDecimal("110"), null));
        PriceRange range = PriceRange.of(bars, TODAY).orElseThrow();
        assertEquals(new BigDecimal("150"), range.high());
        assertEquals(LocalDate.of(2025, 6, 2), range.highOn());
        assertEquals(new BigDecimal("100"), range.low());
        assertEquals(0.2, range.position(new BigDecimal("110")), 1e-9);
        assertEquals(26.67, range.belowHigh(new BigDecimal("110")), 0.01);
        assertEquals(10, range.aboveLow(new BigDecimal("110")), 1e-9);
        assertFalse(range.wholeYear(TODAY), "listed for less than a year in this series");
        PriceRange wider = range.including(new BigDecimal("95"), TODAY);
        assertEquals(TODAY, wider.lowOn());
        assertEquals(0, wider.aboveLow(new BigDecimal("95")));
        assertTrue(PriceRange.of(List.of(), TODAY).isEmpty());
    }
}
