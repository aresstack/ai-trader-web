package com.aresstack.aitrader.analysis.timeframe;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MultiTimeframeAnalysisTest {
    private static List<Candle> closes(double... values) {
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-01-01T09:00:00Z");
        for (int i = 0; i < values.length; i++) {
            BigDecimal close = BigDecimal.valueOf(values[i]);
            candles.add(new Candle(start.plusSeconds(60L * i), close, close, close, close, 1));
        }
        return candles;
    }

    @Test void stretchesEveryTimeframeOverTheFullWidthAndKeepsRealTimes() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis();
        analysis.put(Timeframe.FIVE_YEARS, closes(50, 60, 80, 100));
        analysis.put(Timeframe.ONE_DAY, closes(99, 100));
        List<TimeframePoint> five = analysis.points(Timeframe.FIVE_YEARS, TimeframeMode.ABSOLUTE);
        assertEquals(0.0, five.get(0).x());
        assertEquals(1.0, five.get(3).x());
        assertEquals(2.0 / 3, five.get(2).x(), 1e-9);
        assertEquals(Instant.parse("2026-01-01T09:02:00Z"), five.get(2).time(), "actual candle time survives");
        List<TimeframePoint> day = analysis.points(Timeframe.ONE_DAY, TimeframeMode.ABSOLUTE);
        assertEquals(0.0, day.get(0).x());
        assertEquals(1.0, day.get(1).x(), "both timeframes end at 'now'");
        assertEquals(EnumSet.of(Timeframe.FIVE_YEARS, Timeframe.ONE_DAY), analysis.available());
        assertEquals(new BigDecimal("100.0"), analysis.current().orElseThrow());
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
        java.time.ZoneId zone = java.time.ZoneId.of("Europe/Berlin");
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
        List<Candle> session = Timeframe.ONE_DAY.select(candles, zone);
        assertEquals(4, session.size(), "only Friday survives although Thursday was delivered too");
        assertEquals(new BigDecimal("200"), session.get(0).close());
        assertEquals(candles, Timeframe.THREE_MONTHS.select(candles, zone), "other timeframes keep everything");
        assertTrue(Timeframe.ONE_DAY.intraday());
        assertFalse(Timeframe.SIX_WEEKS.intraday());
    }

    @Test void timeframesAreOrderedLongestFirstWithFixedColours() {
        List<Timeframe> order = Timeframe.longestFirst();
        assertEquals(Timeframe.FIVE_YEARS, order.get(0));
        assertEquals(Timeframe.ONE_DAY, order.get(order.size() - 1));
        assertEquals("#FF4A3D", Timeframe.ONE_DAY.colour(), "warm colours for short periods");
        assertEquals("#FF8C42", Timeframe.ONE_AND_HALF_WEEKS.colour(), "orange between red and yellow");
        assertEquals("#F5B700", Timeframe.THREE_WEEKS.colour());
        assertEquals(9, Timeframe.values().length, "doubling ladder from the last trading day to five years");
        assertEquals(LocalDate.of(2024, 6, 19), Timeframe.TWO_AND_HALF_YEARS.request(LocalDate.of(2026, 12, 19)).startDate());
        assertEquals(LocalDate.of(2026, 12, 9), Timeframe.ONE_AND_HALF_WEEKS.request(LocalDate.of(2026, 12, 19)).startDate());
        assertEquals("#9B6BFF", Timeframe.FIVE_YEARS.colour(), "cool colours for long periods");
        assertEquals(LocalDate.of(2021, 12, 19), Timeframe.FIVE_YEARS.request(LocalDate.of(2026, 12, 19)).startDate());
    }
}
