package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Pivot points from the trading day before, the Trend Detection Index and the Traders Dynamic Index. */
class PivotAndTrendIndicatorsTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private final IndicatorEngine engine = new Ta4jIndicatorEngine();

    private static Candle candle(ZonedDateTime time, double high, double low, double close) {
        return new Candle(time.toInstant(), BigDecimal.valueOf(close), BigDecimal.valueOf(high), BigDecimal.valueOf(low),
                BigDecimal.valueOf(close), 100);
    }

    private static List<Candle> closes(double... values) {
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 3, 2, 9, 0, 0, 0, ZONE);
        for (int i = 0; i < values.length; i++) candles.add(candle(start.plusMinutes(i), values[i] + 1, values[i] - 1, values[i]));
        return candles;
    }

    private double[] line(IndicatorSpec spec, List<Candle> candles, IndicatorContext context, String key) {
        return engine.compute(spec, candles, context).line(key).orElseThrow().values();
    }

    @Test void pivotLevelsOfADayComeFromTheDayBeforeInTheChart() {
        ZonedDateTime monday = ZonedDateTime.of(2026, 3, 2, 9, 0, 0, 0, ZONE);
        List<Candle> candles = List.of(
                candle(monday, 104, 100, 102), candle(monday.plusHours(1), 110, 101, 108), candle(monday.plusHours(2), 109, 98, 105),
                candle(monday.plusDays(1), 120, 104, 118), candle(monday.plusDays(1).plusHours(1), 130, 117, 121),
                candle(monday.plusDays(2), 125, 119, 124));
        IndicatorSpec spec = IndicatorSpec.of(IndicatorType.PIVOT_POINTS);
        IndicatorContext context = new IndicatorContext(List.of(), ZONE);
        double[] pivot = line(spec, candles, context, "pivot");
        assertTrue(Double.isNaN(pivot[0]) && Double.isNaN(pivot[2]), "the first day has no day before it");
        // Monday: high 110, low 98, close 105.
        double p = (110 + 98 + 105) / 3.0;
        assertEquals(p, pivot[3], 1e-9);
        assertEquals(p, pivot[4], 1e-9, "the level holds for the whole day, whatever the day itself does");
        assertEquals(2 * p - 98, line(spec, candles, context, "r1")[3], 1e-9);
        assertEquals(2 * p - 110, line(spec, candles, context, "s1")[3], 1e-9);
        assertEquals(p + 12, line(spec, candles, context, "r2")[4], 1e-9);
        assertEquals(p - 12, line(spec, candles, context, "s2")[4], 1e-9);
        // Tuesday: high 130, low 104, close 121.
        assertEquals((130 + 104 + 121) / 3.0, pivot[5], 1e-9);
        assertEquals("PPT", spec.label());
        assertTrue(IndicatorType.PIVOT_POINTS.needsDailyCandles());
    }

    @Test void dailyCandlesGiveAChartOfTodayItsLevelsAndSkipDaysWithoutTrading() {
        // Monday's chart only; the daily candles end on the Friday before, the weekend has none.
        ZonedDateTime monday = ZonedDateTime.of(2026, 3, 2, 9, 0, 0, 0, ZONE);
        List<Candle> candles = List.of(candle(monday, 51, 49, 50), candle(monday.plusMinutes(1), 52, 50, 51));
        IndicatorSpec spec = IndicatorSpec.of(IndicatorType.PIVOT_POINTS);
        assertTrue(Double.isNaN(line(spec, candles, IndicatorContext.NONE, "pivot")[1]), "no earlier day, no level");
        ZonedDateTime friday = monday.minusDays(3).withHour(0);
        List<Candle> days = List.of(candle(friday.minusDays(1), 70, 60, 65), candle(friday, 48, 42, 45),
                // The running day's own candle must not move its levels.
                candle(monday.withHour(0), 500, 1, 300));
        double[] pivot = line(spec, candles, new IndicatorContext(days, ZONE), "pivot");
        assertEquals(45.0, pivot[0], 1e-9);
        assertEquals(45.0, pivot[1], 1e-9);
        assertEquals(51.0, line(spec, candles, new IndicatorContext(days, ZONE), "r2")[0], 1e-9);
        // A whole day's candle wins over the part of that day the chart shows.
        List<Candle> twoDays = List.of(candle(friday.withHour(17), 46, 44, 45.5), candle(monday, 51, 49, 50));
        assertEquals(45.0, line(spec, twoDays, new IndicatorContext(days, ZONE), "pivot")[1], 1e-9);
        assertEquals((46 + 44 + 45.5) / 3, line(spec, twoDays, new IndicatorContext(List.of(), ZONE), "pivot")[1], 1e-9);
    }

    @Test void trendDetectionIndexMatchesHandCalculation() {
        // Period 2: momentum m[i] = c[i] - c[i-2]; TD = m[i] + m[i-1]; TDI = |TD| - (|m[i-2]| + |m[i-3]|).
        List<Candle> candles = closes(10, 11, 13, 12, 15, 19, 18, 14, 9);
        IndicatorSpec spec = IndicatorSpec.of(IndicatorType.TREND_DETECTION).with("period", 2);
        IndicatorResult result = engine.compute(spec, candles);
        double[] tdi = result.line("tdi").orElseThrow().values();
        double[] td = result.line("td").orElseThrow().values();
        double[] flag = result.line("flag").orElseThrow().values();
        assertEquals(5, result.warmUp());
        assertTrue(Double.isNaN(tdi[4]));
        // m: [2]=3, [3]=1, [4]=2, [5]=7, [6]=3, [7]=-5, [8]=-9
        assertEquals(9, td[5], 1e-9);
        assertEquals(9 - (3 + 1), tdi[5], 1e-9);
        assertEquals(10, td[6], 1e-9);
        assertEquals(10 - (1 + 2), tdi[6], 1e-9);
        assertEquals(-2, td[7], 1e-9);
        assertEquals(2 - (2 + 7), tdi[7], 1e-9, "no trend: the earlier bars moved more");
        assertEquals(-14, td[8], 1e-9);
        assertEquals(14 - (7 + 3), tdi[8], 1e-9);
        assertTrue(flag[5] > 10 && flag[6] == flag[5], "trend up: marker at the top");
        assertEquals(flag[6], flag[7], 1e-9, "without a trend the marker keeps its side");
        assertTrue(flag[8] < -14, "trend down: marker at the bottom");
        assertEquals("TDI 2", spec.label());
        assertEquals(IndicatorType.TREND_DETECTION, IndicatorType.parse("TDI").orElseThrow());
    }

    @Test void tradersDynamicIndexIsSmoothedRsiWithinItsBands() {
        Random random = new Random(11);
        double[] values = new double[200];
        double price = 100;
        for (int i = 0; i < values.length; i++) values[i] = price += random.nextGaussian();
        List<Candle> candles = closes(values);
        IndicatorSpec spec = IndicatorSpec.of(IndicatorType.TRADERS_DYNAMIC);
        IndicatorResult result = engine.compute(spec, candles);
        double[] rsi = engine.compute(IndicatorSpec.of(IndicatorType.RSI).with("period", 13), candles).line("value").orElseThrow().values();
        double[] priceLine = result.line("price").orElseThrow().values();
        double[] signal = result.line("signal").orElseThrow().values();
        double[] middle = result.line("middle").orElseThrow().values();
        double[] upper = result.line("upper").orElseThrow().values();
        double[] lower = result.line("lower").orElseThrow().values();
        assertEquals(46, result.warmUp());
        assertTrue(Double.isNaN(middle[45]));
        for (int i = 46; i < values.length; i++) {
            assertEquals((rsi[i] + rsi[i - 1]) / 2, priceLine[i], 1e-9);
            double seven = 0;
            for (int j = i - 6; j <= i; j++) seven += rsi[j];
            assertEquals(seven / 7, signal[i], 1e-9);
            double mean = 0;
            for (int j = i - 33; j <= i; j++) mean += rsi[j];
            mean /= 34;
            double squares = 0;
            for (int j = i - 33; j <= i; j++) squares += (rsi[j] - mean) * (rsi[j] - mean);
            assertEquals(mean, middle[i], 1e-9);
            assertEquals(mean + 1.6185 * Math.sqrt(squares / 34), upper[i], 1e-9);
            assertEquals(2 * middle[i] - upper[i], lower[i], 1e-9);
        }
        assertEquals("TDYN 13/2/7/34/1.6185", spec.label());
        assertTrue(IndicatorCatalog.search("traders dynamic").contains(IndicatorType.TRADERS_DYNAMIC));
        assertTrue(IndicatorCatalog.search("pivot").contains(IndicatorType.PIVOT_POINTS));
        assertEquals(spec, IndicatorSpec.fromOverlay(spec.toOverlay()).orElseThrow());
    }
}
