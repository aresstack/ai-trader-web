package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** The indicators added to complete the former ProTrader's catalogue: reference values, warm-up, gaps. */
class ExtendedIndicatorsTest {
    private final IndicatorEngine engine = new Ta4jIndicatorEngine();

    /** Close as given, high one above, low one below, open equal to the close. */
    private static List<Candle> closes(double... values) {
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        for (int i = 0; i < values.length; i++) {
            BigDecimal close = BigDecimal.valueOf(values[i]);
            candles.add(new Candle(start.plusSeconds(300L * i), close, close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.ONE), close, 1_000));
        }
        return candles;
    }

    private static Candle bar(int index, double open, double high, double low, double close, long volume) {
        return new Candle(Instant.parse("2026-03-02T09:00:00Z").plusSeconds(300L * index), BigDecimal.valueOf(open),
                BigDecimal.valueOf(high), BigDecimal.valueOf(low), BigDecimal.valueOf(close), volume);
    }

    private static List<Candle> randomWalk(int count) {
        Random random = new Random(7);
        List<Candle> candles = new ArrayList<>();
        double price = 100;
        for (int i = 0; i < count; i++) {
            double open = price;
            double close = open + random.nextGaussian();
            double high = Math.max(open, close) + random.nextDouble();
            double low = Math.min(open, close) - random.nextDouble();
            candles.add(bar(i, open, high, low, close, 500 + random.nextInt(1000)));
            price = close;
        }
        return candles;
    }

    private double[] values(IndicatorSpec spec, List<Candle> candles, String key) {
        return engine.compute(spec, candles).line(key).orElseThrow().values();
    }

    @Test void movingAveragesAndChannelsMatchHandCalculation() {
        List<Candle> candles = closes(1, 2, 3, 4, 5);
        double[] wma = values(IndicatorSpec.of(IndicatorType.WMA).with("period", 3), candles, "value");
        assertTrue(Double.isNaN(wma[1]));
        assertEquals((1 + 2 * 2 + 3 * 3) / 6.0, wma[2], 1e-9, "weights 1, 2, 3");
        assertEquals((3 + 2 * 4 + 3 * 5) / 6.0, wma[4], 1e-9);

        IndicatorResult envelopes = engine.compute(IndicatorSpec.of(IndicatorType.ENVELOPES).with("period", 3).with("percent", 2), candles);
        assertEquals(4.0, envelopes.latest("middle").orElseThrow(), 1e-9);
        assertEquals(4.08, envelopes.latest("upper").orElseThrow(), 1e-9);
        assertEquals(3.92, envelopes.latest("lower").orElseThrow(), 1e-9);
        assertEquals(2, envelopes.warmUp());

        assertEquals(6.0, engine.compute(IndicatorSpec.of(IndicatorType.HIGHEST).with("period", 3), candles).latest("value").orElseThrow(), 1e-9,
                "highest high of the last three bars");
        assertEquals(2.0, engine.compute(IndicatorSpec.of(IndicatorType.LOWEST).with("period", 3), candles).latest("value").orElseThrow(), 1e-9,
                "lowest low of the last three bars");

        double[] wtc = values(IndicatorSpec.of(IndicatorType.WEIGHTED_CLOSE), List.of(bar(0, 10, 12, 8, 11, 100)), "value");
        assertEquals((12 + 8 + 2 * 11) / 4.0, wtc[0], 1e-9);
    }

    @Test void stochasticAndWilliamsMatchHandCalculation() {
        List<Candle> candles = closes(1, 2, 3, 4, 5, 4, 3);
        IndicatorResult fast = engine.compute(IndicatorSpec.of(IndicatorType.STOCHASTIC_FAST).with("period", 3).with("signal", 3), candles);
        double[] k = fast.line("k").orElseThrow().values();
        double[] d = fast.line("d").orElseThrow().values();
        assertTrue(Double.isNaN(k[1]));
        // Bar 2: highest high 4, lowest low 0, close 3 -> 75.
        assertEquals(75.0, k[2], 1e-9);
        assertEquals(75.0, k[3], 1e-9);
        assertEquals(75.0, k[4], 1e-9);
        assertEquals(75.0, d[4], 1e-9, "%D is the 3-bar average of %K");
        // Bar 6: high max(6,5,4)=6, low min(4,3,2)=2, close 3 -> 25.
        assertEquals(25.0, k[6], 1e-9);
        assertEquals(3 + 3 - 2, fast.warmUp());

        IndicatorResult slow = engine.compute(IndicatorSpec.of(IndicatorType.STOCHASTIC_SLOW).with("period", 3)
                .with("smoothing", 2).with("signal", 2), candles);
        double[] slowK = slow.line("k").orElseThrow().values();
        assertTrue(Double.isNaN(slowK[2]), "smoothing adds warm-up");
        assertEquals(75.0, slowK[3], 1e-9);
        // Bar 5: high 6, low 3, close 4 -> fast %K 33.3; slow %K averages it with 75.
        assertEquals((75 + 100.0 / 3) / 2, slowK[5], 1e-9);

        double[] williams = values(IndicatorSpec.of(IndicatorType.WILLIAMS_R).with("period", 3), candles, "value");
        assertEquals(-25.0, williams[2], 1e-9, "Williams %R is %K minus 100");
        assertEquals(-75.0, williams[6], 1e-9);
    }

    @Test void flatBarsKeepTheStochasticDefinedInsteadOfDividingByZero() {
        List<Candle> candles = List.of(bar(0, 5, 5, 5, 5, 10), bar(1, 5, 5, 5, 5, 10), bar(2, 5, 5, 5, 5, 10),
                bar(3, 5, 6, 4, 6, 10), bar(4, 6, 6, 6, 6, 10));
        double[] k = values(IndicatorSpec.of(IndicatorType.STOCHASTIC_FAST).with("period", 2).with("signal", 1), candles, "k");
        assertEquals(50.0, k[1], 1e-9, "no range yet: neutral 50");
        assertEquals(50.0, k[2], 1e-9);
        assertEquals(100.0, k[3], 1e-9);
        assertEquals(100.0, k[4], 1e-9);
        IndicatorResult cci = engine.compute(IndicatorSpec.of(IndicatorType.CCI).with("period", 2), candles);
        for (double value : cci.line("value").orElseThrow().values()) assertFalse(Double.isInfinite(value), "CCI on flat bars");
        double[] ado = values(IndicatorSpec.of(IndicatorType.AD_OSCILLATOR), candles, "value");
        assertTrue(Double.isNaN(ado[0]), "no range, no previous value");
        assertEquals(((6 - 5) + (6 - 4)) / (2.0 * 2), ado[3], 1e-9);
        assertEquals(ado[3], ado[4], 1e-9, "a flat bar repeats the previous value");
    }

    @Test void momentumRocDeviationVolatilityAndAccumulation() {
        List<Candle> candles = closes(100, 110, 99, 121);
        double[] momentum = values(IndicatorSpec.of(IndicatorType.MOMENTUM).with("period", 2), candles, "value");
        assertTrue(Double.isNaN(momentum[1]));
        assertEquals(-1.0, momentum[2], 1e-9);
        assertEquals(11.0, momentum[3], 1e-9);
        IndicatorResult roc = engine.compute(IndicatorSpec.of(IndicatorType.ROC).with("period", 2), candles);
        assertEquals(10.0, roc.latest("value").orElseThrow(), 1e-9, "121 is 10 % above 110");
        assertEquals(IndicatorLine.Style.HISTOGRAM, roc.line("value").orElseThrow().style());
        assertTrue(Double.isNaN(roc.line("value").orElseThrow().at(1)));

        double[] deviation = values(IndicatorSpec.of(IndicatorType.STANDARD_DEVIATION).with("period", 8).with("deviations", 1),
                closes(2, 4, 4, 4, 5, 5, 7, 9), "value");
        assertEquals(2.0, deviation[7], 1e-9, "population standard deviation of the textbook sample");
        double[] doubled = values(IndicatorSpec.of(IndicatorType.STANDARD_DEVIATION).with("period", 8).with("deviations", 2),
                closes(2, 4, 4, 4, 5, 5, 7, 9), "value");
        assertEquals(4.0, doubled[7], 1e-9);

        double[] constantGrowth = new double[12];
        for (int i = 0; i < constantGrowth.length; i++) constantGrowth[i] = 100 * Math.pow(1.01, i);
        double[] volatility = values(IndicatorSpec.of(IndicatorType.HISTORICAL_VOLATILITY).with("period", 5), closes(constantGrowth), "value");
        assertTrue(Double.isNaN(volatility[3]));
        assertEquals(0.0, volatility[4], 1e-9, "equal returns have no volatility");
        double[] swinging = values(IndicatorSpec.of(IndicatorType.HISTORICAL_VOLATILITY).with("period", 3), closes(100, 110, 100), "value");
        double r = Math.log(1.1);
        double mean = 0;
        double expected = Math.sqrt(((r - mean) * (r - mean) + (-r - mean) * (-r - mean)) / 1) * 100;
        assertEquals(expected, swinging[2], 1e-9, "sample deviation of +r and -r");

        List<Candle> bars = List.of(bar(0, 10, 12, 8, 12, 100), bar(1, 12, 13, 9, 9, 50), bar(2, 9, 9, 9, 9, 70));
        double[] adl = values(IndicatorSpec.of(IndicatorType.ACCUMULATION_DISTRIBUTION), bars, "value");
        assertEquals(100.0, adl[0], 1e-9, "close at the high counts the full volume");
        assertEquals(50.0, adl[1], 1e-9, "close at the low subtracts it");
        assertEquals(50.0, adl[2], 1e-9, "a bar without range adds nothing");
    }

    @Test void trendIndicatorsBehaveOnARisingMarket() {
        double[] rising = new double[60];
        for (int i = 0; i < rising.length; i++) rising[i] = 100 + i;
        List<Candle> candles = closes(rising);
        IndicatorResult sar = engine.compute(IndicatorSpec.of(IndicatorType.PARABOLIC_SAR), candles);
        assertEquals(IndicatorLine.Style.DOTS, sar.line("value").orElseThrow().style());
        double[] dots = sar.line("value").orElseThrow().values();
        assertTrue(Double.isNaN(dots[0]));
        for (int i = 10; i < dots.length; i++) assertTrue(dots[i] < candles.get(i).low().doubleValue(), "SAR below the lows in an uptrend at " + i);

        IndicatorResult aroon = engine.compute(IndicatorSpec.of(IndicatorType.AROON).with("period", 10), candles);
        assertEquals(100.0, aroon.latest("up").orElseThrow(), 1e-9, "new high on the last bar");
        assertEquals(0.0, aroon.latest("down").orElseThrow(), 1e-9, "the low lies a full period back");

        IndicatorResult dmi = engine.compute(IndicatorSpec.of(IndicatorType.DMI), candles);
        assertEquals(List.of("dx", "plusDi", "minusDi"), dmi.lines().stream().map(IndicatorLine::key).toList());
        assertTrue(dmi.latest("plusDi").orElseThrow() > dmi.latest("minusDi").orElseThrow());
    }

    @Test void everyIndicatorHonoursItsWarmUpAndRange() {
        List<Candle> candles = randomWalk(300);
        for (IndicatorType type : IndicatorType.values()) {
            IndicatorSpec spec = IndicatorSpec.of(type);
            IndicatorResult result = engine.compute(spec, candles);
            assertFalse(result.lines().isEmpty(), type + " has lines");
            int warmUp = result.warmUp();
            assertTrue(warmUp <= spec.warmUp(), type + " reports at most the announced warm-up");
            for (IndicatorLine line : result.lines()) {
                assertEquals(candles.size(), line.length(), type + "/" + line.key() + " aligned with the candles");
                for (int i = 0; i < line.length(); i++) {
                    double value = line.at(i);
                    assertFalse(Double.isInfinite(value), type + "/" + line.key() + " infinite at " + i);
                    // Supertrend splits into an up and a down line, one of them empty by design;
                    // pivot points have nothing on the first day, however many bars it has;
                    // a company figure has nothing without the provider's statements.
                    if (i >= spec.warmUp() && type != IndicatorType.SUPERTREND && type != IndicatorType.PIVOT_POINTS && !type.fundamental()) assertFalse(Double.isNaN(value), type + "/" + line.key() + " defined after warm-up at " + i);
                    double[] range = type.fixedRange();
                    if (range != null && !Double.isNaN(value) && line.style() != IndicatorLine.Style.HISTOGRAM) {
                        assertTrue(value >= range[0] - 1e-9 && value <= range[1] + 1e-9, type + "/" + line.key() + " " + value + " in range");
                    }
                }
            }
            // Too few candles: no exception, nothing but gaps on period-based indicators.
            IndicatorResult tiny = engine.compute(spec, candles.subList(0, 2));
            assertEquals(2, tiny.lines().get(0).length(), type + " on two candles");
            // Persistence round trip for every type.
            OverlaySpec overlay = spec.toOverlay();
            assertEquals(spec, IndicatorSpec.fromOverlay(overlay).orElseThrow(), type + " round trip");
        }
    }

    @Test void catalogueFindsTheNewIndicatorsByGermanAndEnglishNames() {
        assertEquals(List.of(IndicatorType.STOCHASTIC_FAST, IndicatorType.STOCHASTIC_SLOW), IndicatorCatalog.search("stochastik"));
        assertEquals(List.of(IndicatorType.STOCHASTIC_FAST, IndicatorType.STOCHASTIC_SLOW), IndicatorCatalog.search("Stochastic"));
        assertEquals(List.of(IndicatorType.WILLIAMS_R), IndicatorCatalog.search("williams"));
        assertEquals(List.of(IndicatorType.PARABOLIC_SAR), IndicatorCatalog.search("parabolic"));
        assertTrue(IndicatorCatalog.search("hüllkurve").contains(IndicatorType.ENVELOPES));
        assertTrue(IndicatorCatalog.search("volatil").contains(IndicatorType.HISTORICAL_VOLATILITY));
        assertEquals("SAR 0.02/0.2", IndicatorSpec.of(IndicatorType.PARABOLIC_SAR).label(), "small steps keep their decimals");
        assertEquals("Bollinger 20/2.0", IndicatorSpec.of(IndicatorType.BOLLINGER).label(), "existing labels unchanged");
        assertEquals("SSTOC 10/3/3", IndicatorSpec.of(IndicatorType.STOCHASTIC_SLOW).label());
        assertEquals(IndicatorPlacement.OVERLAY, IndicatorType.PARABOLIC_SAR.placement());
        assertEquals(IndicatorPlacement.PANE, IndicatorType.WILLIAMS_R.placement());
    }
}
