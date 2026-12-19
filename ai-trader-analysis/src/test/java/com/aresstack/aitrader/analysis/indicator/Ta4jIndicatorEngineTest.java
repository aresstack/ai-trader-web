package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class Ta4jIndicatorEngineTest {
    private final IndicatorEngine engine = new Ta4jIndicatorEngine();

    private static List<Candle> closes(double... values) {
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        for (int i = 0; i < values.length; i++) {
            BigDecimal close = BigDecimal.valueOf(values[i]);
            candles.add(new Candle(start.plusSeconds(300L * i), close, close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.ONE), close, 1_000 + i));
        }
        return candles;
    }

    private static List<Candle> randomWalk(int count) {
        Random random = new Random(3);
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-01-05T09:00:00Z");
        double price = 100;
        for (int i = 0; i < count; i++) {
            double open = price;
            double close = open + random.nextGaussian();
            double high = Math.max(open, close) + random.nextDouble();
            double low = Math.min(open, close) - random.nextDouble();
            candles.add(new Candle(start.plusSeconds(86_400L * i), BigDecimal.valueOf(open), BigDecimal.valueOf(high),
                    BigDecimal.valueOf(low), BigDecimal.valueOf(close), 500 + random.nextInt(1000)));
            price = close;
        }
        return candles;
    }

    @Test void smaMatchesHandCalculationAndBlanksWarmUp() {
        IndicatorResult result = engine.compute(IndicatorSpec.of(IndicatorType.SMA).with("period", 3), closes(1, 2, 3, 4, 5));
        double[] values = result.line("value").orElseThrow().values();
        assertTrue(Double.isNaN(values[0]) && Double.isNaN(values[1]), "two warm-up bars");
        assertEquals(2.0, values[2], 1e-9);
        assertEquals(3.0, values[3], 1e-9);
        assertEquals(4.0, values[4], 1e-9);
        assertEquals(2, result.warmUp());
        assertEquals(4.0, result.latest("value").orElseThrow(), 1e-9);
        assertEquals("SMA 3", result.spec().label());
    }

    @Test void emaReactsFasterThanSmaOnAJump() {
        List<Candle> candles = closes(10, 10, 10, 10, 10, 10, 10, 10, 10, 10, 20, 20, 20);
        double ema = engine.compute(IndicatorSpec.of(IndicatorType.EMA).with("period", 5), candles).latest("value").orElseThrow();
        double sma = engine.compute(IndicatorSpec.of(IndicatorType.SMA).with("period", 5), candles).latest("value").orElseThrow();
        assertTrue(ema > sma, "EMA " + ema + " should lead SMA " + sma + " after a jump");
    }

    @Test void bollingerBandsEncloseTheMiddle() {
        IndicatorResult result = engine.compute(IndicatorSpec.of(IndicatorType.BOLLINGER), randomWalk(120));
        double upper = result.latest("upper").orElseThrow();
        double middle = result.latest("middle").orElseThrow();
        double lower = result.latest("lower").orElseThrow();
        assertTrue(upper > middle && middle > lower);
        assertEquals(3, result.lines().size());
        assertEquals(IndicatorPlacement.OVERLAY, result.placement());
    }

    @Test void oscillatorsStayWithinTheirRanges() {
        List<Candle> candles = randomWalk(200);
        IndicatorResult rsi = engine.compute(IndicatorSpec.of(IndicatorType.RSI), candles);
        for (double value : rsi.line("value").orElseThrow().values()) {
            if (!Double.isNaN(value)) assertTrue(value >= 0 && value <= 100, "RSI " + value);
        }
        assertArrayEquals(new double[] {30, 70}, IndicatorType.RSI.guides());
        IndicatorResult adx = engine.compute(IndicatorSpec.of(IndicatorType.ADX), candles);
        assertEquals(List.of("adx", "plusDi", "minusDi"), adx.lines().stream().map(IndicatorLine::key).toList());
        for (double value : adx.line("adx").orElseThrow().values()) {
            if (!Double.isNaN(value)) assertTrue(value >= 0 && value <= 100, "ADX " + value);
        }
        IndicatorResult risingRsi = engine.compute(IndicatorSpec.of(IndicatorType.RSI).with("period", 5),
                closes(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12));
        assertEquals(100.0, risingRsi.latest("value").orElseThrow(), 1e-6, "only gains means RSI 100");
    }

    @Test void macdAtrObvAndSupertrendProduceTheirLines() {
        List<Candle> candles = randomWalk(200);
        IndicatorResult macd = engine.compute(IndicatorSpec.of(IndicatorType.MACD), candles);
        assertEquals(List.of("macd", "signal", "histogram"), macd.lines().stream().map(IndicatorLine::key).toList());
        assertEquals(IndicatorLine.Style.HISTOGRAM, macd.line("histogram").orElseThrow().style());
        double m = macd.latest("macd").orElseThrow();
        double s = macd.latest("signal").orElseThrow();
        assertEquals(m - s, macd.latest("histogram").orElseThrow(), 1e-9, "histogram is MACD minus signal");
        assertEquals(26 + 9 - 1, macd.warmUp());

        IndicatorResult atr = engine.compute(IndicatorSpec.of(IndicatorType.ATR), candles);
        assertTrue(atr.latest("value").orElseThrow() > 0);

        IndicatorResult obv = engine.compute(IndicatorSpec.of(IndicatorType.OBV), candles);
        double[] values = obv.line("value").orElseThrow().values();
        assertEquals(0, obv.warmUp());
        double expected = 0;
        for (int i = 1; i < candles.size(); i++) {
            int sign = candles.get(i).close().compareTo(candles.get(i - 1).close());
            expected += sign * candles.get(i).volume().doubleValue();
            assertEquals(expected, values[i], 1e-6, "OBV accumulates signed volume at " + i);
        }

        IndicatorResult supertrend = engine.compute(IndicatorSpec.of(IndicatorType.SUPERTREND), candles);
        double[] up = supertrend.line("up").orElseThrow().values();
        double[] down = supertrend.line("down").orElseThrow().values();
        int defined = 0;
        for (int i = 0; i < candles.size(); i++) {
            if (!Double.isNaN(up[i]) || !Double.isNaN(down[i])) defined++;
            // Switch points carry both lines; elsewhere the active line sits on the trend's side of the price.
            if (!Double.isNaN(up[i]) && Double.isNaN(down[i])) assertTrue(up[i] <= candles.get(i).close().doubleValue() + 1e-9, "up line sits below price");
            if (!Double.isNaN(down[i]) && Double.isNaN(up[i])) assertTrue(down[i] >= candles.get(i).close().doubleValue() - 1e-9, "down line sits above price");
        }
        assertTrue(defined > candles.size() - 15, "supertrend defined after warm-up");
    }

    @Test void specsRoundTripThroughOverlaySettingsAndClampParameters() {
        IndicatorSpec spec = IndicatorSpec.of(IndicatorType.MACD).with("fast", 8).with("slow", 21);
        OverlaySpec overlay = spec.toOverlay();
        assertEquals("MACD", overlay.type());
        assertEquals(spec, IndicatorSpec.fromOverlay(overlay).orElseThrow());
        assertEquals("MACD 8/21/9", spec.label());
        assertTrue(IndicatorSpec.fromOverlay(new OverlaySpec("UNKNOWN", Map.of())).isEmpty());
        IndicatorSpec clamped = IndicatorSpec.of(IndicatorType.SMA).with("period", 100000);
        assertEquals(500, clamped.intValue("period"), "parameters are clamped to their range");
        IndicatorSpec fractional = IndicatorSpec.of(IndicatorType.BOLLINGER).with("deviations", 2.5).with("period", 20.4);
        assertEquals(2.5, fractional.value("deviations"));
        assertEquals(20, fractional.intValue("period"), "integer parameters snap to whole numbers");
        assertEquals(List.of(IndicatorType.RSI, IndicatorType.ADX), IndicatorCatalog.search("stärke"));
        assertEquals(List.of(IndicatorType.BOLLINGER), IndicatorCatalog.search("boll"));
        assertEquals(IndicatorType.values().length, IndicatorCatalog.search("").size());
    }

    @Test void emptyInputYieldsNoLines() {
        IndicatorResult result = engine.compute(IndicatorSpec.of(IndicatorType.RSI), List.of());
        assertTrue(result.lines().isEmpty());
        IndicatorResult single = engine.compute(IndicatorSpec.of(IndicatorType.SMA), closes(42));
        assertEquals(1, single.line("value").orElseThrow().length());
    }
}
