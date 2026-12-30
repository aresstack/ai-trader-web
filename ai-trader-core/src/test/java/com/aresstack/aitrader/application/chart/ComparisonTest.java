package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A second security in percent: which of its prices belongs to which candle, and where both begin. */
class ComparisonTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final double NONE = Double.NaN;
    private static final AggregationPeriod MINUTE = AggregationPeriod.ONE_MINUTE, FIVE = AggregationPeriod.FIVE_MINUTES, DAY = AggregationPeriod.ONE_DAY;

    @Test void everyCandleGetsTheLastPriceKnownAtItsEnd() {
        List<Candle> chart = candles("15:30 1", "15:31 1", "15:33 1", "15:34 1");
        List<Candle> other = candles("15:31 50", "15:32 51", "15:34 52");
        assertArrayEquals(new double[]{NONE, 50, 51, 52}, Comparison.align(chart, MINUTE, other, MINUTE, NONE, BERLIN));
        assertArrayEquals(new double[]{48, 50, 51, 52}, Comparison.align(chart, MINUTE, other, MINUTE, 48, BERLIN), "davor gilt der letzte Schluss");
        assertArrayEquals(new double[]{48, 48, 48, 48}, Comparison.align(chart, MINUTE, List.of(), MINUTE, 48, BERLIN));
        assertEquals(0, Comparison.align(List.of(), MINUTE, other, MINUTE, 48, BERLIN).length);
    }

    @Test void coarserCandlesCountOnlyOnceTheyAreOverExceptTheNewestOne() {
        List<Candle> chart = candles("15:30 1", "15:34 1", "15:36 1", "15:37 1");
        List<Candle> other = candles("15:30 50", "15:35 51");
        assertArrayEquals(new double[]{49, 50, 50, 51}, Comparison.align(chart, MINUTE, other, FIVE, 49, BERLIN),
                "die laufende Kerze zählt nur bei der letzten Kerze des Charts");
        List<Candle> coarse = candles("15:30 1", "15:35 1");
        assertArrayEquals(new double[]{54, 57}, Comparison.align(coarse, FIVE, candles("15:30 50", "15:34 54", "15:35 55", "15:38 57", "15:41 60"), MINUTE, NONE, BERLIN));
    }

    @Test void daysAreMatchedByDateWhateverTheHour() {
        List<Candle> chart = List.of(at("2026-10-23T22:00:00Z", 1), at("2026-10-26T23:00:00Z", 1), at("2026-10-27T23:00:00Z", 1));
        List<Candle> other = List.of(at("2026-10-24T04:00:00Z", 10), at("2026-10-27T05:00:00Z", 11));
        assertArrayEquals(new double[]{10, 11, 11}, Comparison.align(chart, DAY, other, DAY, NONE, BERLIN));
        List<Candle> minutes = List.of(at("2026-10-27T14:30:00Z", 1), at("2026-10-28T14:30:00Z", 1));
        assertArrayEquals(new double[]{10, 11}, Comparison.align(minutes, MINUTE, other, DAY, NONE, BERLIN), "der Schluss eines Tages ist erst danach bekannt");
    }

    @Test void aPriceThatIsOnlyCarriedAlongIsToldApart() {
        List<Candle> chart = candles("15:00 1", "15:30 1", "17:29 1", "17:59 1", "18:05 1", "21:59 1");
        List<Candle> other = candles("15:30 50", "17:28 51", "17:29 52");
        assertArrayEquals(new boolean[]{true, false, false, false, true, true}, Comparison.resting(chart, MINUTE, other, MINUTE, BERLIN),
                "vor dem ersten Kurs und mehr als eine halbe Stunde nach dem letzten");
        assertArrayEquals(new boolean[]{true, true, true, true, true, true}, Comparison.resting(chart, MINUTE, List.of(), MINUTE, BERLIN));
        List<Candle> days = List.of(at("2026-10-23T22:00:00Z", 1), at("2026-10-26T23:00:00Z", 1), at("2026-11-04T23:00:00Z", 1));
        List<Candle> ended = List.of(at("2026-10-24T04:00:00Z", 10));
        assertArrayEquals(new boolean[]{false, false, true}, Comparison.resting(days, DAY, ended, DAY, BERLIN), "ein Feiertag ist noch keine Ruhe");
        assertArrayEquals(new boolean[6], Comparison.resting(chart, MINUTE, ended, DAY, BERLIN), "aus Tageskerzen lässt sich nichts über Minuten sagen");
    }

    @Test void theCloseBeforeADayComesFromTheDailyCandles() {
        List<Candle> daily = List.of(at("2026-12-22T23:00:00Z", 10), at("2026-12-27T23:00:00Z", 11), at("2026-12-28T23:00:00Z", 12));
        assertEquals(11, Comparison.closeBefore(daily, LocalDate.of(2026, 12, 29), BERLIN));
        assertEquals(12, Comparison.closeBefore(daily, LocalDate.of(2026, 12, 30), BERLIN));
        assertTrue(Double.isNaN(Comparison.closeBefore(daily, LocalDate.of(2026, 12, 23), BERLIN)));
        assertTrue(Double.isNaN(Comparison.closeBefore(List.of(), LocalDate.of(2026, 12, 23), BERLIN)));
    }

    @Test void aWholeDayBeginsWithTheCloseBeforeItAndAPartWithTheCandleBeforeThePart() {
        List<Candle> chart = candles("15:30 101", "15:31 102", "15:32 104");
        double[] other = {200, 202, 201};
        assertEquals(100, Comparison.ownBase(chart, 0, 100));
        assertEquals(199, Comparison.otherBase(other, 0, 100, 199));
        assertEquals(101, Comparison.ownBase(chart, 1, 100));
        assertEquals(200, Comparison.otherBase(other, 1, 100, 199));
        assertEquals(104, Comparison.ownBase(chart, 9, 100), "rechts neben der letzten Kerze");
        assertEquals(101, Comparison.ownBase(chart, 0, NONE), "ohne Schluss davor beginnt es mit der ersten Kerze");
        assertEquals(200, Comparison.otherBase(other, 0, NONE, 199), "beide beginnen am selben Moment");
        assertEquals(200, Comparison.otherBase(other, 0, 100, NONE));
        assertTrue(Double.isNaN(Comparison.ownBase(List.of(), 0, 100)));
    }

    @Test void aSecurityWithoutAPriceYetBeginsWithItsFirst() {
        double[] other = {NONE, NONE, 50, 51};
        assertEquals(50, Comparison.otherBase(other, 0, NONE, NONE));
        assertEquals(50, Comparison.otherBase(other, 2, 100, NONE));
        assertEquals(50, Comparison.otherBase(other, 3, 100, NONE));
        assertEquals(51, Comparison.otherBase(other, 4, 100, NONE));
        assertTrue(Double.isNaN(Comparison.otherBase(new double[]{NONE, NONE}, 0, 100, NONE)));
        assertEquals(2, Comparison.percent(51, 50), 1e-9);
        assertTrue(Double.isNaN(Comparison.percent(NONE, 50)));
        assertTrue(Double.isNaN(Comparison.percent(50, NONE)));
        assertTrue(Double.isNaN(Comparison.percent(50, 0)));
    }

    private static List<Candle> candles(String... rows) {
        List<Candle> candles = new ArrayList<>();
        for (String row : rows) {
            String[] parts = row.split(" ");
            candles.add(at("2026-12-29T" + parts[0] + ":00Z", Double.parseDouble(parts[1])));
        }
        return candles;
    }

    private static Candle at(String time, double close) {
        BigDecimal price = BigDecimal.valueOf(close);
        return new Candle(Instant.parse(time), price, price, price, price, 100);
    }
}
