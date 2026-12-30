package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.adx.ADXIndicator;
import org.ta4j.core.indicators.adx.DXIndicator;
import org.ta4j.core.indicators.adx.MinusDIIndicator;
import org.ta4j.core.indicators.adx.PlusDIIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.supertrend.SuperTrendIndicator;
import org.ta4j.core.num.Num;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RSI, ATR, ADX and Supertrend begin with the plain average of the first bars. The library begins with the first bar
 * alone; once that is forgotten both have to say the same. The beginning itself is checked against printed and
 * independently worked out figures in KnownResultsTest.
 */
class WilderIndicatorsTest {
    private final Ta4jIndicatorEngine engine = new Ta4jIndicatorEngine();

    private static List<Candle> walk(int seed, int days) {
        Random random = new Random(seed);
        List<Candle> candles = new ArrayList<>();
        double close = 100;
        for (int i = 0; i < days; i++) {
            double open = close * (1 + 0.004 * random.nextGaussian());
            double next = open * (1 + 0.015 * random.nextGaussian());
            candles.add(candle(i, open, Math.max(open, next) * (1 + 0.006 * random.nextDouble()), Math.min(open, next) * (1 - 0.006 * random.nextDouble()), next));
            close = next;
        }
        return candles;
    }

    private static Candle candle(int day, double open, double high, double low, double close) {
        return new Candle(Instant.parse("2022-01-03T00:00:00Z").plus(Duration.ofDays(day)), price(open), price(high), price(low), price(close), 1_000);
    }

    /** Bars with a range of one around each close. */
    private static List<Candle> closes(double... closes) {
        List<Candle> candles = new ArrayList<>();
        for (double close : closes) candles.add(candle(candles.size(), close, close + 0.5, close - 0.5, close));
        return candles;
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private double[] line(IndicatorType type, String key, int period, List<Candle> candles) {
        return engine.compute(IndicatorSpec.of(type).with("period", period), candles).line(key).orElseThrow().values();
    }

    @Test void afterAYearTheLibrarySaysTheSame() {
        for (int seed = 0; seed < 4; seed++) {
            List<Candle> candles = walk(seed, 700);
            BarSeries series = Ta4jIndicatorEngine.series(candles);
            same(new RSIIndicator(new ClosePriceIndicator(series), 14), line(IndicatorType.RSI, "value", 14, candles), "RSI");
            same(new ATRIndicator(series, 14), line(IndicatorType.ATR, "value", 14, candles), "ATR");
            same(new ADXIndicator(series, 14), line(IndicatorType.ADX, "adx", 14, candles), "ADX");
            same(new PlusDIIndicator(series, 14), line(IndicatorType.ADX, "plusDi", 14, candles), "+DI");
            same(new MinusDIIndicator(series, 14), line(IndicatorType.DMI, "minusDi", 14, candles), "-DI");
            same(new DXIndicator(series, 14), line(IndicatorType.DMI, "dx", 14, candles), "DX");
            double[] up = line(IndicatorType.SUPERTREND, "up", 10, candles);
            double[] down = line(IndicatorType.SUPERTREND, "down", 10, candles);
            double[] supertrend = new double[up.length];
            for (int i = 0; i < up.length; i++) supertrend[i] = candles.get(i).close().doubleValue() >= up[i] ? up[i] : down[i];
            same(new SuperTrendIndicator(series, 10, 3.0), supertrend, "Supertrend");
        }
    }

    private static void same(Indicator<Num> library, double[] mine, String name) {
        for (int i = 450; i < mine.length; i++) assertEquals(library.getValue(i).doubleValue(), mine[i], 1e-6, name + " at bar " + i);
    }

    @Test void theFirstBarsCountAlike() {
        // Three days up by 2, one down by 3: three quarters of six against a quarter of three.
        double[] rsi = line(IndicatorType.RSI, "value", 4, closes(100, 102, 104, 106, 103, 103));
        assertTrue(Double.isNaN(rsi[3]));
        assertEquals(100 * 6 / 9.0, rsi[4], 1e-9);
        assertEquals(100 * 6 / 9.0, rsi[5], 1e-9, "a day without a move leaves the share of the gains as it is");
        // Ranges: 1 on the first day, then from the last close to the far end of the bar: 2.5, 2.5, 2.5, 3.5.
        double[] range = line(IndicatorType.ATR, "value", 4, closes(100, 102, 104, 106, 103, 103));
        assertTrue(Double.isNaN(range[3]));
        assertEquals(((1 + 2.5 + 2.5 + 2.5) / 4 * 3 + 3.5) / 4, range[4], 1e-9);
    }

    @Test void aPriceThatDoesNotMoveIsNeitherStrongNorWeak() {
        List<Candle> still = new ArrayList<>();
        for (int i = 0; i < 60; i++) still.add(candle(i, 50, 50, 50, 50));
        assertEquals(50, line(IndicatorType.RSI, "value", 14, still)[59]);
        assertEquals(0, line(IndicatorType.ATR, "value", 14, still)[59]);
        for (String key : List.of("adx", "plusDi", "minusDi")) assertEquals(0, line(IndicatorType.ADX, key, 14, still)[59], key);
        assertEquals(0, line(IndicatorType.DMI, "dx", 14, still)[59]);
        assertEquals(50, line(IndicatorType.SUPERTREND, "up", 10, still)[59]);
    }

    @Test void supertrendBeginsOnTheSideThePriceCameFrom() {
        double[] falling = new double[40], rising = new double[40];
        for (int i = 0; i < 40; i++) {
            falling[i] = 200 - i;
            rising[i] = 100 + i;
        }
        assertFalse(Double.isNaN(line(IndicatorType.SUPERTREND, "down", 10, closes(falling))[10]), "above a price that has been falling");
        assertTrue(Double.isNaN(line(IndicatorType.SUPERTREND, "up", 10, closes(falling))[10]));
        assertFalse(Double.isNaN(line(IndicatorType.SUPERTREND, "up", 10, closes(rising))[10]), "below a price that has been rising");
        // The line follows the price and never gives way.
        double[] line = line(IndicatorType.SUPERTREND, "up", 10, closes(rising));
        for (int i = 11; i < 40; i++) assertTrue(line[i] >= line[i - 1], "bar " + i);
    }

    @Test void copesWithHistoriesThatAreTooShort() {
        for (IndicatorType type : List.of(IndicatorType.RSI, IndicatorType.ATR, IndicatorType.ADX, IndicatorType.DMI, IndicatorType.SUPERTREND)) {
            for (int size : new int[] {1, 2, 9, 14}) {
                IndicatorResult result = engine.compute(IndicatorSpec.of(type).with("period", 14), walk(1, size));
                for (IndicatorLine line : result.lines()) for (double value : line.values()) assertTrue(Double.isNaN(value), type + " with " + size + " bars");
            }
        }
    }
}
