package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseTest {
    private final List<DailyBar> bars = Prices.random(7, 420, LocalDate.of(2024, 1, 2));
    private final Course course = Course.of(bars);

    @Test void theLinesAreTheOnesTheChartShows() {
        same(course.sma20, IndicatorType.SMA, 20, 1e-9);
        same(course.sma50, IndicatorType.SMA, 50, 1e-9);
        same(course.sma200, IndicatorType.SMA, 200, 1e-9);
        same(course.atr, IndicatorType.ATR, 14, 1e-6);
        same(course.rsi, IndicatorType.RSI, 14, 1e-6);
    }

    private void same(double[] mine, IndicatorType type, int period, double tolerance) {
        IndicatorEngine engine = new Ta4jIndicatorEngine();
        List<Candle> candles = bars.stream().map(bar -> new Candle(bar.session().atTime(12, 0).toInstant(ZoneOffset.UTC), bar.open(), bar.high(), bar.low(),
                bar.close(), bar.volume())).toList();
        double[] chart = engine.compute(IndicatorSpec.of(type).with("period", period), candles).line("value").orElseThrow().values();
        assertEquals(chart.length, mine.length);
        for (int i = period + 1; i < mine.length; i++) assertEquals(chart[i], mine[i], tolerance, type + " " + period + " am Tag " + i);
    }

    @Test void highestAndLowestTakeTheLaterOfEquals() {
        Course flat = Course.of(Prices.from(LocalDate.of(2025, 1, 2)).to(100, 5).bars());
        assertEquals(4, flat.highest(0, 4));
        assertEquals(4, flat.lowest(0, 4));
        assertEquals(2, flat.highest(-5, 2));
    }

    @Test void aTrendNeedsTheLongLineAndItsDirection() {
        Course rising = Course.of(Prices.from(LocalDate.of(2024, 1, 2)).to(50, 1).to(100, 260).bars());
        assertTrue(rising.uptrend(rising.last()));
        assertFalse(rising.downtrend(rising.last()));
        assertFalse(rising.uptrend(200), "die Richtung der 200-Tage-Linie ist hier noch nicht bekannt");

        Course falling = Course.of(Prices.from(LocalDate.of(2024, 1, 2)).to(100, 1).to(50, 260).bars());
        assertTrue(falling.downtrend(falling.last()));
    }

    @Test void theVolumeIsComparedWithTheDaysBefore() {
        Course busy = Course.of(Prices.from(LocalDate.of(2025, 1, 2)).to(100, 40).day(100, 101, 99, 100, 250_000).bars());
        assertEquals(2.5, busy.relativeVolume(busy.last()), 1e-9);
        assertTrue(Double.isNaN(busy.relativeVolume(10)), "zehn Tage sind kein Vergleich");
    }
}
