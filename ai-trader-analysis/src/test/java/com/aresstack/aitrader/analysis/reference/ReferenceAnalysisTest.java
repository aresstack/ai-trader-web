package com.aresstack.aitrader.analysis.reference;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReferenceAnalysisTest {
    private static final ZoneId UTC = ZoneOffset.UTC;

    /** Daily candles ending on the given date; close from the function, high/low ±1 around it, volume 1000 except the last. */
    private static List<Candle> daily(LocalDate end, int days, java.util.function.IntToDoubleFunction close, long lastVolume) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            LocalDate date = end.minusDays(days - 1 - i);
            double value = close.applyAsDouble(i);
            BigDecimal c = BigDecimal.valueOf(value);
            candles.add(new Candle(date.atStartOfDay(UTC).toInstant(), c, BigDecimal.valueOf(value + 1), BigDecimal.valueOf(value - 1), c,
                    i == days - 1 ? lastVolume : 1000));
        }
        return candles;
    }

    @Test void computesAveragesRangeYtdAndRelativeVolume() {
        LocalDate end = LocalDate.of(2026, 12, 18);
        // Rising by one each day for 400 days: the averages lag the price by a known amount.
        List<Candle> candles = daily(end, 400, i -> 1000 + i, 2000);
        ReferenceLevels levels = new ReferenceAnalysis(new com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine(), UTC)
                .compute(candles).orElseThrow();
        assertEquals(400, levels.tradingDays());
        assertEquals(1399.0, levels.current());
        assertEquals(1399 - 24.5, levels.average(50).orElseThrow() + 0.0, 1e-9, "SMA 50 of a straight line lags by (50-1)/2");
        assertEquals(1399 - 99.5, levels.average(200).orElseThrow(), 1e-9);
        assertTrue(levels.average(20).isPresent() && levels.average(38).isPresent() && levels.average(100).isPresent());
        assertEquals(1400.0, levels.high52(), "highest high within the last year");
        assertEquals(1399 - 365 - 1, levels.low52(), 1e-9, "lowest low within 365 days, the window's first day included");
        assertEquals(1400.0, levels.historicHigh());
        assertEquals(end, levels.historicHighDate());
        assertEquals(LocalDate.of(2025, 11, 14), levels.from());
        double lastClose2025 = 1000 + (400 - 1 - (int) java.time.temporal.ChronoUnit.DAYS.between(LocalDate.of(2025, 12, 31), end));
        assertEquals((1399 / lastClose2025 - 1) * 100, levels.ytdPercent(), 1e-9, "YTD against the last close of the previous year");
        assertEquals(2.0, levels.relativeVolume(), 1e-9, "twice the usual volume");
        assertNotNull(levels.rsi());
        assertNotNull(levels.atr());
        assertNotNull(levels.adx());
        assertTrue(levels.rsi() > 90, "a straight rise is overbought");
        assertNull(levels.lastCross(), "lines that never cross have no cross");
        assertTrue(levels.zones().isEmpty(), "a straight line has no swing points");
        assertEquals(1, levels.yearsOfHistory());
    }

    @Test void theOldYearStaysUntilTheNewOneHasATradingDay() {
        ReferenceAnalysis analysis = new ReferenceAnalysis(new com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine(), UTC);
        // 1 January: no price of the new year yet, so the figure is that of the whole old year, not an empty one.
        List<Candle> old = daily(LocalDate.of(2026, 12, 31), 400, i -> 1000 + i, 1000);
        double before = 1399 - 365, close = 1399;
        assertEquals((close / before - 1) * 100, analysis.compute(old).orElseThrow().ytdPercent(), 1e-9);
        List<Candle> begun = new ArrayList<>(old);
        begun.addAll(daily(LocalDate.of(2027, 1, 4), 1, i -> 1413, 1000));
        assertEquals((1413 / close - 1) * 100, analysis.compute(begun).orElseThrow().ytdPercent(), 1e-9, "from its first day on the new year counts");
    }

    @Test void findsTheLastGoldenOrDeathCross() {
        LocalDate end = LocalDate.of(2026, 12, 18);
        // Falling for 300 days, then rising for 150: the 50-day line crosses above the 200-day line late in the rise.
        List<Candle> candles = daily(end, 450, i -> i < 300 ? 2000 - i : 1700 + (i - 300) * 3, 1000);
        ReferenceLevels levels = new ReferenceAnalysis(new com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine(), UTC)
                .compute(candles).orElseThrow();
        assertNotNull(levels.lastCross());
        assertEquals(ReferenceLevels.TrendCross.Kind.GOLDEN, levels.lastCross().kind());
        assertTrue(levels.lastCross().date().isAfter(end.minusDays(150)) && levels.lastCross().date().isBefore(end), levels.lastCross().date().toString());
        List<Candle> falling = daily(end, 450, i -> i < 300 ? 1000 + i : 1300 - (i - 300) * 3, 1000);
        ReferenceLevels down = new ReferenceAnalysis(new com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine(), UTC)
                .compute(falling).orElseThrow();
        assertEquals(ReferenceLevels.TrendCross.Kind.DEATH, down.lastCross().kind());
    }

    @Test void clustersSwingPointsIntoSupportAndResistanceZones() {
        LocalDate end = LocalDate.of(2026, 12, 18);
        // A price oscillating between 90 and 110 around 100 with a period of 20 days: lows cluster near 90, highs near 110.
        List<Candle> candles = daily(end, 260, i -> 100 + 10 * Math.sin(i * 2 * Math.PI / 20), 1000);
        ReferenceAnalysis analysis = new ReferenceAnalysis(new com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine(), UTC);
        ReferenceLevels levels = analysis.compute(candles).orElseThrow();
        assertFalse(levels.supports().isEmpty(), "lows form a support");
        assertFalse(levels.resistances().isEmpty(), "highs form a resistance");
        PriceZone support = levels.supports().get(0);
        assertTrue(support.high() < levels.current() && support.low() >= 88 && support.high() <= 92, support.toString());
        assertTrue(support.touches() >= 10, "every trough touched it: " + support.touches());
        PriceZone resistance = levels.resistances().get(0);
        assertTrue(resistance.low() > levels.current() && resistance.low() >= 108 && resistance.high() <= 112, resistance.toString());
        assertNotNull(support.lastTouch());
        assertTrue(levels.zones().size() <= 2 * ReferenceAnalysis.ZONES_PER_SIDE);
    }

    @Test void shortHistoriesYieldOnlyWhatTheyCanSupport() {
        LocalDate end = LocalDate.of(2026, 12, 18);
        ReferenceLevels levels = new ReferenceAnalysis(new com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine(), UTC)
                .compute(daily(end, 30, i -> 50 + i, 1000)).orElseThrow();
        assertTrue(levels.average(20).isPresent());
        assertTrue(levels.average(50).isEmpty(), "no 50-day line from 30 days");
        assertTrue(levels.average(200).isEmpty());
        assertNull(levels.lastCross());
        assertNotNull(levels.high52());
        assertNull(levels.ytdPercent(), "the history does not reach the start of the year, nor the previous year's close");
        assertTrue(new ReferenceAnalysis().compute(List.of()).isEmpty());
    }
}
