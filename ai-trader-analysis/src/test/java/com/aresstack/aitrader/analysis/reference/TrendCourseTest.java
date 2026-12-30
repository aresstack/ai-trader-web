package com.aresstack.aitrader.analysis.reference;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Situation.Trend;
import com.aresstack.aitrader.domain.evidence.Verdict;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntToDoubleFunction;

import static org.junit.jupiter.api.Assertions.*;

class TrendCourseTest {
    private static final ZoneId UTC = ZoneOffset.UTC;
    private static final LocalDate LAST = LocalDate.of(2026, 12, 29);

    /** One candle a day until {@link #LAST}, weekends included; the calendar plays no part in the rule. */
    private static List<Candle> daily(int days, IntToDoubleFunction close) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            BigDecimal value = BigDecimal.valueOf(close.applyAsDouble(i));
            candles.add(new Candle(LAST.minusDays(days - 1 - i).atStartOfDay(UTC).toInstant(), value, value, value, value, 1000));
        }
        return candles;
    }

    private static TrendReading reading(List<TrendReading> readings, TrendHorizon horizon) {
        return readings.stream().filter(one -> one.horizon() == horizon).findFirst().orElseThrow();
    }

    private static Trend trend(List<TrendReading> readings, TrendHorizon horizon) {
        return reading(readings, horizon).trend();
    }

    @Test void aPriceThatRisesForAYearRisesOverAllThree() {
        List<TrendReading> readings = TrendCourse.of(daily(400, i -> 100 + i), UTC).latest();
        assertEquals(List.of(TrendHorizon.SHORT, TrendHorizon.MEDIUM, TrendHorizon.LONG), readings.stream().map(TrendReading::horizon).toList());
        for (TrendReading one : readings) assertEquals(Trend.UP, one.trend(), one.toString());
        TrendReading week = readings.getFirst();
        assertEquals(499 - 9.5, week.average(), 1e-9, "the average of twenty closes on a straight line is half of them behind");
        assertEquals((499 / 489.5 - 1) * 100, week.distance(), 1e-9);
        assertTrue(week.rising());
        // Known from the 25th day on, and it was so from the beginning.
        assertEquals(400 - 24, week.sessions());
        assertTrue(week.longer());
        assertEquals(LAST.minusDays(375), week.since());
    }

    @Test void aFallOfAWeekShowsInTheShortestFirst() {
        // A long rise, then five days that take back forty of it.
        List<TrendReading> readings = TrendCourse.of(daily(400, i -> i < 395 ? 100 + i : 494 - 8 * (i - 394)), UTC).latest();
        assertEquals(Trend.DOWN, trend(readings, TrendHorizon.SHORT));
        assertEquals(Trend.SIDEWAYS, trend(readings, TrendHorizon.MEDIUM), "below the average of fifty days, which still rises");
        assertTrue(reading(readings, TrendHorizon.MEDIUM).rising());
        assertEquals(Trend.UP, trend(readings, TrendHorizon.LONG));
        assertFalse(reading(readings, TrendHorizon.SHORT).longer());
    }

    @Test void aRecoveryAboveAFallingAverageIsNoTrendYet() {
        List<TrendReading> readings = TrendCourse.of(daily(400, i -> i < 397 ? 900 - i : 503 + 40 * (i - 396)), UTC).latest();
        TrendReading longest = reading(readings, TrendHorizon.LONG);
        assertEquals(Trend.SIDEWAYS, longest.trend());
        assertTrue(longest.distance() > 0 && !longest.rising());
    }

    @Test void aYoungPaperIsToldOnlyWhatCanBeSaid() {
        List<TrendReading> readings = TrendCourse.of(daily(80, i -> 100 + i), UTC).latest();
        assertEquals(Trend.UP, trend(readings, TrendHorizon.SHORT));
        assertEquals(Trend.UP, trend(readings, TrendHorizon.MEDIUM));
        TrendReading longest = reading(readings, TrendHorizon.LONG);
        assertFalse(longest.isKnown());
        assertEquals("Langfristig unbekannt", TrendWords.sentence(longest));
        assertEquals("Für den Schnitt der letzten 200 Handelstage braucht es 220 Handelstage, bekannt sind erst 80.", TrendWords.reckoning(longest, "USD"));
        assertEquals(List.of(), TrendCourse.of(List.of(), UTC).latest());
        assertEquals(List.of(), TrendCourse.EMPTY.at(12, LAST));
    }

    /** The newest price counts, whether its day is among the candles already or not; one from before says nothing new. */
    @Test void theRunningPriceTakesThePlaceOfItsDay() {
        TrendCourse course = TrendCourse.of(daily(400, i -> 100 + i), UTC);
        List<TrendReading> crashed = course.at(400, LAST);
        assertEquals(Trend.SIDEWAYS, trend(crashed, TrendHorizon.SHORT), "far below, but the average has not turned after one day");
        assertEquals(1, reading(crashed, TrendHorizon.SHORT).sessions());
        assertEquals(LAST, reading(crashed, TrendHorizon.SHORT).since());
        TrendReading same = reading(course.at(499, LAST), TrendHorizon.SHORT);
        assertEquals(reading(course.latest(), TrendHorizon.SHORT), same);

        LocalDate next = LAST.plusDays(1);
        TrendReading tomorrow = reading(course.at(500, next), TrendHorizon.SHORT);
        assertEquals(same.sessions() + 1, tomorrow.sessions());
        assertEquals(500 - 9.5, tomorrow.average(), 1e-9);
        assertEquals(course.latest(), course.at(1, LAST.minusDays(3)));
        assertEquals(course.latest(), course.at(Double.NaN, next));
        assertEquals(course.latest(), course.at(1, null));
    }

    /** What is said with the running price is what the finished day says once it is over. */
    @Test void theReadingOfTheDayIsTheOneOfItsClose() {
        java.util.Random random = new java.util.Random(7);
        double[] walk = new double[600];
        walk[0] = 100;
        for (int i = 1; i < walk.length; i++) walk[i] = walk[i - 1] * (1 + 0.02 * random.nextGaussian());
        for (int days = 30; days < walk.length; days += 7) {
            int end = days;
            List<Candle> all = daily(walk.length, i -> walk[i]).subList(0, end);
            TrendCourse whole = TrendCourse.of(all, UTC), before = TrendCourse.of(all.subList(0, end - 1), UTC);
            LocalDate day = all.getLast().time().atZone(UTC).toLocalDate();
            assertEquals(whole.latest().toString(), before.at(walk[end - 1], day).toString());
            // And the rule for whole series, by which such trends are measured, says the same.
            double[] closes = java.util.Arrays.copyOf(walk, end);
            for (TrendReading reading : whole.latest()) {
                byte[] trends = reading.horizon().trends(closes);
                assertEquals(reading.trend().ordinal(), trends[end - 1]);
                if (!reading.isKnown()) continue;
                int first = end - reading.sessions();
                for (int i = first; i < end; i++) assertEquals(trends[end - 1], trends[i]);
                assertTrue(reading.longer() == (trends[first - 1] == 0) && trends[first - 1] != trends[end - 1]);
            }
        }
    }

    @Test void aShareSplitIsNoCrash() {
        List<TrendReading> readings = TrendCourse.of(daily(400, i -> i < 390 ? 100 + i : (100 + i) / 4.0), UTC).latest();
        for (TrendReading one : readings) assertEquals(Trend.UP, one.trend(), one.toString());
    }

    @Test void theWordsSayHowLongAndWhy() {
        List<Candle> candles = daily(400, i -> i < 395 ? 100 + i : 494 - 8 * (i - 394));
        List<TrendReading> readings = TrendCourse.of(candles, UTC).latest();
        TrendReading week = reading(readings, TrendHorizon.SHORT);
        assertTrue(TrendWords.sentence(week).matches("Kurzfristig abwärts (seit \\d Handelstagen|erst seit einem Handelstag)"), TrendWords.sentence(week));
        assertEquals("Der Kurs liegt 5,9 % unter dem Schnitt der letzten 20 Handelstage (482,45 $), und der fällt.",
                TrendWords.reckoning(new TrendReading(TrendHorizon.SHORT, Trend.DOWN, 454, 482.45, false, 2, LAST, false, 400), "USD"));
        assertEquals("Der Kurs liegt 25 % über dem Schnitt der letzten 200 Handelstage (80,00 €), aber der fällt noch.",
                TrendWords.reckoning(new TrendReading(TrendHorizon.LONG, Trend.SIDEWAYS, 100, 80, false, 2, LAST, false, 400), "EUR"));
        assertEquals("Der Kurs liegt auf dem Schnitt der letzten 50 Handelstage (80,00 €), und der steigt.",
                TrendWords.reckoning(new TrendReading(TrendHorizon.MEDIUM, Trend.UP, 80.001, 80, true, 2, LAST, false, 400), "EUR"));
        assertEquals("Mittelfristig ohne klaren Trend erst seit einem Handelstag",
                TrendWords.sentence(new TrendReading(TrendHorizon.MEDIUM, Trend.SIDEWAYS, 80, 81, true, 1, LAST, false, 400)));
        assertEquals("Langfristig aufwärts seit dem 01.03.2026",
                TrendWords.sentence(new TrendReading(TrendHorizon.LONG, Trend.UP, 80, 70, true, 212, LocalDate.of(2026, 3, 1), false, 900)));
        assertEquals("Langfristig aufwärts mindestens seit dem 01.03.2026",
                TrendWords.sentence(new TrendReading(TrendHorizon.LONG, Trend.UP, 80, 70, true, 212, LocalDate.of(2026, 3, 1), true, 432)));
        assertEquals("Kurzfristig aufwärts seit mindestens 4 Handelstagen",
                TrendWords.sentence(new TrendReading(TrendHorizon.SHORT, Trend.UP, 80, 70, true, 4, LAST, true, 28)));
    }

    @Test void theRecordNamesTheUsualFigureBesideIt() {
        EvidenceSubject subject = new EvidenceSubject("indicator/trend-50/up", EvidenceFamily.INDICATOR, "Mittelfristig aufwärts", Expectation.HIGHER, "Regel");
        Outcome ten = new Outcome(10, 900, 400, 0.6, 0.4, 54.2, 0.5, 52.1, -0.1, 0.3, 0.5, 300, 0.1, Verdict.NO_DIFFERENCE);
        Outcome twenty = new Outcome(20, 880, 400, 1.2, 0.8, 56.2, 1.1, 55.1, -0.1, 0.3, 1.0, 300, 0.1, Verdict.NO_DIFFERENCE);
        LocalDate from = LocalDate.of(2017, 1, 2);
        EvidenceReport report = new EvidenceReport(subject, Situation.ANY, 700, from, from.plusYears(6), LAST, 0.7, List.of(ten, twenty));
        assertEquals("Begann so ein Trend, stand der Kurs nach 20 Handelstagen in 56 % der Fälle höher (sonst 55 %). Kein messbarer Vorteil.",
                TrendWords.record(TrendHorizon.MEDIUM, report, true));
        assertEquals("Begann bei Aktien so ein Trend, stand der Kurs nach zehn Handelstagen in 54 % der Fälle höher (sonst 52 %). Kein messbarer Vorteil.",
                TrendWords.record(TrendHorizon.SHORT, report, false));
        Outcome few = new Outcome(60, 12, 8, 1.2, 0.8, 56.2, 1.1, 55.1, -0.1, 0.3, 1.0, 3, 0.1, Verdict.TOO_FEW);
        assertEquals("", TrendWords.record(TrendHorizon.LONG, new EvidenceReport(subject, Situation.ANY, 700, from, from.plusYears(6), LAST, 0.7, List.of(few)), true));
    }
}
