package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.domain.statistics.VolatilityComparison;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison.Level;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile.Span;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VolatilityMeasureTest {
    /** Up and down by the same factor: twenty changes of ±x have the standard deviation x·√(20/19). */
    private static double[] zigzag(int count, double step) {
        double[] closes = new double[count];
        for (int i = 0; i < count; i++) closes[i] = 100 * Math.exp(i % 2 == 0 ? 0 : step);
        return closes;
    }

    @Test void theFigureIsTheStandardDeviationOfTheDailyChangesScaledToAYear() {
        VolatilityProfile profile = VolatilityMeasure.of(Days.history("DEMO", zigzag(41, 0.01))).orElseThrow();
        assertEquals(0.01 * Math.sqrt(20 / 19.0) * Math.sqrt(252), profile.recent(), 1e-9);
        assertEquals(Days.day(40), profile.asOf());
    }

    @Test void aSteadyRiseIsNoFluctuation() {
        VolatilityProfile profile = VolatilityMeasure.of(Days.history("DEMO", Days.closes(60, day -> 0.01))).orElseThrow();
        assertEquals(0, profile.recent(), 1e-9);
    }

    @Test void lessThanAMonthOfDaysSaysNothing() {
        assertTrue(VolatilityMeasure.of(Days.history("DEMO", zigzag(20, 0.01))).isEmpty());
        assertEquals(20, VolatilityMeasure.of(Days.history("DEMO", zigzag(21, 0.01))).orElseThrow().spans().get(0).sessions());
    }

    @Test void longerSpansAppearAsSoonAsThereAreEnoughDays() {
        assertEquals(List.of(20, 60, 120), VolatilityMeasure.of(Days.history("DEMO", zigzag(249, 0.01))).orElseThrow()
                .spans().stream().map(Span::sessions).toList());
        List<Span> all = VolatilityMeasure.of(Days.history("DEMO", zigzag(501, 0.01))).orElseThrow().spans();
        assertEquals(List.of(20, 60, 120, 250), all.stream().map(Span::sessions).toList());
        assertEquals(List.of(250, 250, 250, 250), all.stream().map(Span::compared).toList());
    }

    /** 230 calm days, then twenty days with four times the changes. */
    @Test void theLastTwelveMonthsTellWhetherTheNewestSpanIsRestless() {
        double[] closes = new double[271];
        closes[0] = 100;
        for (int i = 1; i < closes.length; i++) closes[i] = closes[i - 1] * Math.exp((i % 2 == 0 ? -1 : 1) * (i > 250 ? 0.04 : 0.01));
        Span month = VolatilityMeasure.of(Days.history("DEMO", closes)).orElseThrow().spans().get(0);
        double calm = 0.01 * Math.sqrt(20 / 19.0 * 252);
        assertEquals(4 * calm, month.recent(), 1e-9);
        assertEquals(calm, month.usual(), 1e-9);
        assertEquals(calm, month.calm(), 1e-9);
        assertEquals(250, month.compared());
        assertEquals(249 / 250.0, month.rank(), 1e-9);
        assertTrue(month.wild() <= month.recent());
    }

    @Test void theCourseHasAValueForEveryDayOfTheYearAndEndsWithTheNewest() {
        var prices = Days.history("DEMO", zigzag(600, 0.01));
        var course = VolatilityMeasure.course(prices);
        VolatilityProfile profile = VolatilityMeasure.of(prices).orElseThrow();
        assertEquals(250, course.size());
        assertEquals(profile.asOf(), course.getLast().day());
        assertEquals(profile.recent(), course.getLast().volatility(), 1e-12);
        assertTrue(VolatilityMeasure.course(Days.history("DEMO", zigzag(15, 0.01))).isEmpty());
        assertEquals(1, VolatilityMeasure.course(Days.history("DEMO", zigzag(21, 0.01))).size());
    }

    @Test void tenPercentOfTheSpansLieOutsideTheMarksOnEachSide() {
        double[] noise = Days.noise(7, 600, 0.02);
        Span month = VolatilityMeasure.of(Days.history("DEMO", Days.closes(600, day -> noise[day]))).orElseThrow().spans().get(0);
        // The same spans once more, one by one, as a second opinion.
        double[] past = new double[250];
        for (int back = 0; back < 250; back++) {
            double[] changes = new double[20];
            for (int i = 0; i < 20; i++) changes[i] = Math.log(1 + noise[599 - back - i]);
            double mean = Arrays.stream(changes).average().orElseThrow();
            past[back] = Math.sqrt(Arrays.stream(changes).map(change -> Math.pow(change - mean, 2)).sum() / 19 * 252);
        }
        assertEquals(25, Arrays.stream(past).filter(value -> value < month.calm()).count());
        assertEquals(125, Arrays.stream(past).filter(value -> value < month.usual()).count());
        assertEquals(25, Arrays.stream(past).filter(value -> value > month.wild()).count());
        assertEquals(past[0], month.recent(), 1e-9);
    }

    private static VolatilityProfile profile(Span... spans) {
        return new VolatilityProfile("DEMO", Days.FIRST, List.of(spans));
    }

    private static Span span(int sessions, double usual, double wild) {
        return new Span(sessions, usual, usual * 0.8, usual, wild, 0.5, 250);
    }

    @Test void aPriceIsDearWhenItCountsOnMoreThanThereUsuallyAndRarelyWas() {
        VolatilityProfile calm = profile(span(20, 0.20, 0.24));
        assertEquals(Level.CHEAP, calm.compare(0.18, 30).orElseThrow().level());
        assertEquals(Level.USUAL, calm.compare(0.195, 30).orElseThrow().level());
        assertEquals(Level.USUAL, calm.compare(0.25, 30).orElseThrow().level());
        assertEquals(Level.DEAR, calm.compare(0.26, 30).orElseThrow().level());
        // A restless year: what is far above the middle has still been there often enough.
        assertEquals(Level.USUAL, profile(span(20, 0.40, 0.70)).compare(0.60, 30).orElseThrow().level());
    }

    @Test void aProductIsComparedOverSpansOfItsOwnRemainingTime() {
        VolatilityProfile profile = profile(span(20, 0.2, 0.3), span(60, 0.3, 0.4), span(120, 0.4, 0.5));
        assertEquals(20, profile.closest(7).orElseThrow().sessions());
        assertEquals(20, profile.closest(30).orElseThrow().sessions());
        assertEquals(60, profile.closest(90).orElseThrow().sessions());
        assertEquals(120, profile.closest(365).orElseThrow().sessions());
        assertEquals(0.3, profile.compare(0.3, 90).orElseThrow().span().usual(), 1e-12);
    }

    @Test void nothingIsCalledUsualAfterAFewMonths() {
        VolatilityProfile young = VolatilityMeasure.of(Days.history("DEMO", zigzag(100, 0.01))).orElseThrow();
        assertFalse(young.spans().get(0).comparable());
        assertTrue(young.compare(0.4, 30).isEmpty());
        assertTrue(profile(span(20, 0.2, 0.3)).compare(Double.NaN, 30).isEmpty());
        assertTrue(profile(span(20, 0.2, 0.3)).compare(0, 30).isEmpty());
    }

    @Test void theComparisonIsSaidInPlainWords() {
        VolatilityComparison dear = profile(new Span(20, 0.31, 0.18, 0.27, 0.36, 0.7, 250)).compare(0.42, 30).orElseThrow();
        assertEquals("teuer gegenüber den letzten zwölf Monaten", dear.label());
        assertEquals("Im Preis stecken 42 % Schwankung im Jahr. In den letzten zwölf Monaten waren es meist 27 %, "
                + "selten mehr als 36 %, zuletzt 31 %.", dear.explanation());
        assertEquals("üblich für die letzten zwölf Monate", profile(span(20, 0.3, 0.4)).compare(0.31, 30).orElseThrow().label());
    }
}
