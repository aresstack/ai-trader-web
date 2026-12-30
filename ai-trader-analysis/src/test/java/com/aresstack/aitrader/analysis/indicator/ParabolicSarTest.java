package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.ParabolicSarIndicator;
import org.ta4j.core.num.Num;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Parabolic SAR of the engine against the one of the library, which it replaces only because that is slow. */
class ParabolicSarTest {
    private final Ta4jIndicatorEngine engine = new Ta4jIndicatorEngine();

    private static List<Candle> walk(int seed, int days) {
        Random random = new Random(seed);
        List<Candle> candles = new ArrayList<>();
        Instant first = Instant.parse("2016-01-04T00:00:00Z");
        double close = 100;
        for (int i = 0; i < days; i++) {
            double open = close * (1 + 0.004 * random.nextGaussian());
            double next = Math.max(1, open * (1 + 0.015 * random.nextGaussian()));
            double high = Math.max(open, next) * (1 + 0.006 * Math.abs(random.nextGaussian()));
            double low = Math.min(open, next) * (1 - 0.006 * Math.abs(random.nextGaussian()));
            candles.add(new Candle(first.plus(Duration.ofDays(i)), price(open), price(high), price(low), price(next), 1_000));
            close = next;
        }
        return candles;
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private double[] sar(IndicatorSpec spec, List<Candle> candles) {
        return engine.compute(spec, candles).line("value").orElseThrow().values();
    }

    @Test void givesTheValuesOfTheLibrary() {
        for (int seed = 0; seed < 6; seed++) {
            List<Candle> candles = walk(seed, 400);
            BarSeries series = Ta4jIndicatorEngine.series(candles);
            for (double[] setting : new double[][] {{0.02, 0.2}, {0.05, 0.4}, {0.1, 0.1}}) {
                Num step = series.numFactory().numOf(setting[0]);
                ParabolicSarIndicator library = new ParabolicSarIndicator(series, step, series.numFactory().numOf(setting[1]), step);
                double[] expected = new double[candles.size()];
                expected[0] = Double.NaN;
                for (int i = 1; i < expected.length; i++) expected[i] = library.getValue(i).doubleValue();
                double[] actual = sar(new IndicatorSpec(IndicatorType.PARABOLIC_SAR, Map.of("step", setting[0], "maximum", setting[1])), candles);
                assertArrayEquals(expected, actual, 1e-7, "seed " + seed + ", step " + setting[0]);
            }
        }
    }

    @Test void copesWithTheShortestHistories() {
        IndicatorSpec spec = IndicatorSpec.of(IndicatorType.PARABOLIC_SAR);
        for (int size = 1; size <= 3; size++) assertEquals(size, sar(spec, walk(1, size)).length);
        assertTrue(Double.isNaN(sar(spec, walk(1, 1))[0]));
    }

    @Test void tenYearsAreNoWait() {
        List<Candle> candles = walk(3, 2600);
        // The library takes about 30 seconds for these.
        assertTimeout(Duration.ofSeconds(5), () -> {
            for (int i = 0; i < 100; i++) sar(IndicatorSpec.of(IndicatorType.PARABOLIC_SAR), candles);
        });
    }
}
