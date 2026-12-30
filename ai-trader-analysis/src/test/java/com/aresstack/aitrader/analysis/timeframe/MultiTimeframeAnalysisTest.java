package com.aresstack.aitrader.analysis.timeframe;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MultiTimeframeAnalysisTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant END = ZonedDateTime.of(2026, 12, 18, 17, 30, 0, 0, BERLIN).toInstant();

    private static List<Candle> closes(double... values) {
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-01-01T09:00:00Z");
        for (int i = 0; i < values.length; i++) {
            BigDecimal close = BigDecimal.valueOf(values[i]);
            candles.add(new Candle(start.plusSeconds(60L * i), close, close, close, close, 1));
        }
        return candles;
    }

    /** Daily candles ending at {@link #END}, reaching back the given number of days. */
    private static List<Candle> daily(int days) {
        List<Candle> candles = new ArrayList<>();
        for (int i = days; i >= 0; i--) {
            BigDecimal close = BigDecimal.valueOf(100 + i % 7);
            candles.add(new Candle(END.minus(Duration.ofDays(i)), close, close, close, close, 1));
        }
        return candles;
    }

    @Test void completeHistoryUsesTheFullWidthAndKeepsRealTimes() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis(BERLIN);
        analysis.put(Timeframe.ONE_YEAR, daily(363));
        analysis.put(Timeframe.ONE_DAY, closes(99, 100));
        TimeframeCoverage coverage = analysis.coverage(Timeframe.ONE_YEAR).orElseThrow();
        assertTrue(coverage.complete(), "two days short of a year is weekend alignment, not missing history");
        assertEquals(1.0, coverage.fraction());
        List<TimeframePoint> year = analysis.points(Timeframe.ONE_YEAR, TimeframeMode.ABSOLUTE);
        assertEquals(0.0, year.get(0).x());
        assertEquals(1.0, year.get(year.size() - 1).x());
        assertEquals(END.minus(Duration.ofDays(363)), year.get(0).time(), "actual candle time survives");
        List<TimeframePoint> day = analysis.points(Timeframe.ONE_DAY, TimeframeMode.ABSOLUTE);
        assertEquals(0.0, day.get(0).x(), "the last trading day is as wide as its session");
        assertEquals(1.0, day.get(1).x(), "both timeframes end at 'now'");
        assertEquals(EnumSet.of(Timeframe.ONE_YEAR, Timeframe.ONE_DAY), analysis.available());
        assertEquals(new BigDecimal("100.0"), analysis.current().orElseThrow());
    }

    @Test void incompleteHistoryLeavesTheMissingSpanEmptyInsteadOfStretching() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis(BERLIN);
        int fiveYears = (int) Duration.between(END.atZone(BERLIN).minusYears(5), END.atZone(BERLIN)).toDays();
        analysis.put(Timeframe.EIGHT_YEARS, daily(fiveYears));
        TimeframeCoverage coverage = analysis.coverage(Timeframe.EIGHT_YEARS).orElseThrow();
        assertFalse(coverage.complete());
        assertEquals(END.atZone(BERLIN).minusYears(8).toInstant(), coverage.nominalStart(), "the axis is anchored to the requested span");
        assertEquals(0.625, coverage.fraction(), 0.002, "five of eight years occupy the right five eighths");
        List<TimeframePoint> points = analysis.points(Timeframe.EIGHT_YEARS, TimeframeMode.ABSOLUTE);
        assertEquals(0.375, points.get(0).x(), 0.002, "the first candle sits after the empty three eighths");
        assertEquals(1.0, points.get(points.size() - 1).x());
        assertEquals(points.size(), analysis.candles(Timeframe.EIGHT_YEARS).size(), "no padding or interpolation");
        assertEquals(0.1875, coverage.leadX(END.atZone(BERLIN).minusYears(8).plusMonths(18).toInstant()), 0.002,
                "axis ticks inside the empty stretch are proportional to time");
        assertTrue(coverage.missing().toDays() > 1000);
    }

    @Test void hoveringTheEmptyStretchFindsNoSample() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis(BERLIN);
        analysis.put(Timeframe.EIGHT_YEARS, daily(4 * 365));
        assertTrue(analysis.nearest(Timeframe.EIGHT_YEARS, TimeframeMode.ABSOLUTE, 0.2).isEmpty(), "nothing to mark before the history");
        TimeframePoint last = analysis.nearest(Timeframe.EIGHT_YEARS, TimeframeMode.ABSOLUTE, 1.0).orElseThrow();
        assertEquals(END, last.time());
        TimeframePoint first = analysis.nearest(Timeframe.EIGHT_YEARS, TimeframeMode.ABSOLUTE, 0.5).orElseThrow();
        assertEquals(END.minus(Duration.ofDays(4 * 365)), first.time(), "the first candle is the nearest sample just right of the gap");
        TimeframePoint middle = analysis.nearest(Timeframe.EIGHT_YEARS, TimeframeMode.ABSOLUTE, 0.75).orElseThrow();
        assertEquals(END.minus(Duration.ofDays(2 * 365)), middle.time(), "binary search by position, not by index");
    }

    @Test void modesScaleOnlyThePriceAxis() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis();
        analysis.put(Timeframe.ONE_YEAR, closes(80, 120, 100));
        List<TimeframePoint> absolute = analysis.points(Timeframe.ONE_YEAR, TimeframeMode.ABSOLUTE);
        assertEquals(120.0, absolute.get(1).value());
        List<TimeframePoint> relative = analysis.points(Timeframe.ONE_YEAR, TimeframeMode.RELATIVE_TO_CURRENT);
        assertEquals(-20.0, relative.get(0).value(), 1e-9, "80 is 20 % below today's 100");
        assertEquals(0.0, relative.get(2).value(), 1e-9, "today is the reference");
        List<TimeframePoint> performance = analysis.points(Timeframe.ONE_YEAR, TimeframeMode.PERFORMANCE);
        assertEquals(50.0, performance.get(1).value(), 1e-9, "120 is 50 % above the start");
        assertEquals(25.0, analysis.change(Timeframe.ONE_YEAR).orElseThrow(), 1e-9);
        double[] range = analysis.range(List.of(Timeframe.ONE_YEAR), TimeframeMode.ABSOLUTE).orElseThrow();
        assertEquals(80.0, range[0]);
        assertEquals(120.0, range[1]);
    }

    @Test void missingDataIsSimplyUnavailable() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis();
        assertTrue(analysis.isEmpty());
        assertTrue(analysis.points(Timeframe.THREE_WEEKS, TimeframeMode.ABSOLUTE).isEmpty());
        assertTrue(analysis.range(List.of(Timeframe.THREE_WEEKS), TimeframeMode.ABSOLUTE).isEmpty());
        assertTrue(analysis.change(Timeframe.THREE_WEEKS).isEmpty());
        assertTrue(analysis.coverage(Timeframe.THREE_WEEKS).isEmpty());
        analysis.put(Timeframe.THREE_WEEKS, List.of());
        assertFalse(analysis.available().contains(Timeframe.THREE_WEEKS), "empty candles do not count as data");
        analysis.put(Timeframe.SIX_WEEKS, closes(42));
        assertEquals(1.0, analysis.points(Timeframe.SIX_WEEKS, TimeframeMode.ABSOLUTE).get(0).x(), "a lone candle is 'now'");
        double[] flat = analysis.range(List.of(Timeframe.SIX_WEEKS), TimeframeMode.ABSOLUTE).orElseThrow();
        assertTrue(flat[0] < 42 && flat[1] > 42, "a flat series still gets a visible band");
        assertEquals(Timeframe.SIX_WEEKS, analysis.longest(EnumSet.allOf(Timeframe.class)).orElseThrow());
    }

    @Test void findsTheCandleCoveringAnInstantInOtherTimeframes() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis();
        analysis.put(Timeframe.ONE_YEAR, closes(10, 11, 12, 13, 14));
        Instant base = Instant.parse("2026-01-01T09:00:00Z");
        TimeframePoint hit = analysis.at(Timeframe.ONE_YEAR, TimeframeMode.ABSOLUTE, base.plusSeconds(150)).orElseThrow();
        assertEquals(12.0, hit.value(), "the candle starting at or before the instant covers it");
        assertEquals(base.plusSeconds(120), hit.time());
        assertEquals(10.0, analysis.at(Timeframe.ONE_YEAR, TimeframeMode.ABSOLUTE, base).orElseThrow().value(), "exact start");
        assertTrue(analysis.at(Timeframe.ONE_YEAR, TimeframeMode.ABSOLUTE, base.minusSeconds(1)).isEmpty(), "before the range");
        assertEquals(14.0, analysis.at(Timeframe.ONE_YEAR, TimeframeMode.ABSOLUTE, base.plusSeconds(290)).orElseThrow().value(),
                "within one spacing after the last candle still belongs to it");
        assertTrue(analysis.at(Timeframe.ONE_YEAR, TimeframeMode.ABSOLUTE, base.plusSeconds(400)).isEmpty(), "far after the range");
        assertTrue(analysis.at(Timeframe.ONE_DAY, TimeframeMode.ABSOLUTE, base).isEmpty(), "no data, no marker");
    }

    @Test void lastTradingDayKeepsOnlyTheLatestSessionInTheData() {
        Instant friday = Instant.parse("2026-12-18T08:00:00Z");
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            BigDecimal close = BigDecimal.valueOf(100 + i);
            candles.add(new Candle(friday.minusSeconds(86_400).plusSeconds(3600L * i), close, close, close, close, 1));
        }
        for (int i = 0; i < 4; i++) {
            BigDecimal close = BigDecimal.valueOf(200 + i);
            candles.add(new Candle(friday.plusSeconds(3600L * i), close, close, close, close, 1));
        }
        List<Candle> session = Timeframe.ONE_DAY.select(candles, BERLIN);
        assertEquals(4, session.size(), "only Friday survives although Thursday was delivered too");
        assertEquals(new BigDecimal("200"), session.get(0).close());
        assertEquals(candles, Timeframe.THREE_MONTHS.select(candles, BERLIN), "other timeframes keep everything");
        assertTrue(Timeframe.ONE_DAY.intraday());
        assertFalse(Timeframe.SIX_WEEKS.intraday());
        assertTrue(Timeframe.ONE_DAY.span().isEmpty(), "the session defines its own width");
    }

    @Test void timeframesAreAPowerOfTwoLadderLongestFirstWithFixedColours() {
        List<Timeframe> order = Timeframe.longestFirst();
        assertEquals(Timeframe.EIGHT_YEARS, order.get(0));
        assertEquals(Timeframe.ONE_DAY, order.get(order.size() - 1));
        assertEquals(10, Timeframe.values().length, "8J 4J 2J 1J 6M 3M 6W 3W 1½W 1T");
        assertEquals(List.of("8J", "4J", "2J", "1J", "6M", "3M", "6W", "3W", "1½W", "1T"),
                order.stream().map(Timeframe::abbreviation).toList());
        assertEquals("#FF4A3D", Timeframe.ONE_DAY.colour(), "warm colours for short periods");
        assertEquals("#FF8C42", Timeframe.ONE_AND_HALF_WEEKS.colour(), "orange between red and yellow");
        assertEquals("#F5B700", Timeframe.THREE_WEEKS.colour());
        assertEquals("#4A90E2", Timeframe.ONE_YEAR.colour(), "blue");
        assertEquals("#A560FF", Timeframe.EIGHT_YEARS.colour(), "violet for the longest period");
        LocalDate today = LocalDate.of(2026, 12, 19);
        assertEquals(LocalDate.of(2018, 12, 19), Timeframe.EIGHT_YEARS.request(today).startDate());
        assertEquals(LocalDate.of(2022, 12, 19), Timeframe.FOUR_YEARS.request(today).startDate());
        assertEquals(LocalDate.of(2024, 12, 19), Timeframe.TWO_YEARS.request(today).startDate());
        assertEquals(LocalDate.of(2026, 12, 9), Timeframe.ONE_AND_HALF_WEEKS.request(today).startDate());
        assertEquals(LocalDate.of(2026, 12, 15), Timeframe.ONE_DAY.request(today).startDate(), "a few days so a weekend still yields a session, but no more than come back in minutes");
    }
}
