package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.sound.IndicatorSignal.Direction;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When an indicator signals: once at the moment, by its own parameters, and not again while the value trembles. */
class IndicatorSignalTest {
    private static final Optional<Direction> NOTHING = Optional.empty();

    /** Twenty closed candles of range 1 around 100, then a running one that closes at the given price. */
    private static List<Candle> candles(double close) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i <= 20; i++) {
            double price = i == 20 ? close : 100;
            candles.add(new Candle(Instant.parse("2026-01-05T09:00:00Z").plusSeconds(60L * i), BigDecimal.valueOf(100),
                    BigDecimal.valueOf(Math.max(price, 100) + 0.5), BigDecimal.valueOf(Math.min(price, 100) - 0.5), BigDecimal.valueOf(price), 1));
        }
        return candles;
    }

    private static IndicatorResult result(IndicatorSpec spec, String key, double value) {
        return new IndicatorResult(spec, List.of(line(key, value)), 0);
    }

    private static IndicatorLine line(String key, double value) {
        double[] values = new double[21];
        Arrays.fill(values, value);
        return new IndicatorLine(key, key, values, IndicatorLine.Style.LINE);
    }

    @Test void thePriceCrossingAnAverageSignalsOnceAndNotWhileItTrembles() {
        IndicatorSpec sma = IndicatorSpec.of(IndicatorType.SMA);
        IndicatorSignal signal = new IndicatorSignal();
        assertEquals(NOTHING, signal.next(result(sma, "value", 100), candles(99)), "the first result only tells where things stand");
        assertEquals(NOTHING, signal.next(result(sma, "value", 100), candles(99.5)));
        assertEquals(NOTHING, signal.next(result(sma, "value", 100), candles(100.05)), "a hair above the line is not yet a crossing");
        assertEquals(Optional.of(Direction.UP), signal.next(result(sma, "value", 100), candles(100.3)));
        assertEquals(NOTHING, signal.next(result(sma, "value", 100), candles(99.95)), "trembling around the line stays silent");
        assertEquals(NOTHING, signal.next(result(sma, "value", 100), candles(100.2)));
        assertEquals(Optional.of(Direction.DOWN), signal.next(result(sma, "value", 100), candles(99.6)));
    }

    @Test void theRsiSignalsByTheLinesSetAtTheIndicator() {
        IndicatorSpec rsi = IndicatorSpec.of(IndicatorType.RSI);
        assertArrayEquals(new double[] {30, 70}, rsi.guides(), "preset as before");
        assertEquals("RSI 14", rsi.label(), "the lines do not lengthen the name");
        IndicatorSignal signal = new IndicatorSignal();
        assertEquals(NOTHING, signal.next(result(rsi, "value", 50), candles(100)));
        assertEquals(Optional.of(Direction.UP), signal.next(result(rsi, "value", 71), candles(100)));
        assertEquals(NOTHING, signal.next(result(rsi, "value", 69.5), candles(100)), "just under the line it has not left yet");
        assertEquals(NOTHING, signal.next(result(rsi, "value", 72), candles(100)));
        assertEquals(NOTHING, signal.next(result(rsi, "value", 50), candles(100)), "coming back makes no sound");
        assertEquals(Optional.of(Direction.DOWN), signal.next(result(rsi, "value", 29), candles(100)));

        IndicatorSpec own = rsi.with("upper", 80).with("lower", 20);
        assertArrayEquals(new double[] {20, 80}, own.guides());
        IndicatorSignal wide = new IndicatorSignal();
        assertEquals(NOTHING, wide.next(result(own, "value", 50), candles(100)));
        assertEquals(NOTHING, wide.next(result(own, "value", 75), candles(100)), "70 no longer counts once the user set 80");
        assertEquals(Optional.of(Direction.UP), wide.next(result(own, "value", 81), candles(100)));
    }

    @Test void twoAveragesCrossingAndAResetThatOnlyLooks() {
        IndicatorSpec fast = IndicatorSpec.of(IndicatorType.SMA);
        IndicatorSpec slow = fast.with("period", 50);
        IndicatorSignal signal = new IndicatorSignal();
        assertEquals(NOTHING, signal.next(result(fast, "value", 99), candles(100), result(slow, "value", 100)));
        assertEquals(Optional.of(Direction.UP), signal.next(result(fast, "value", 100.2), candles(100), result(slow, "value", 100)));
        signal.reset();
        assertEquals(NOTHING, signal.next(result(fast, "value", 99), candles(100), result(slow, "value", 100)), "after a reset it starts anew");
    }

    @Test void theMacdCrossingItsSignalLineAndIndicatorsWithoutAMoment() {
        IndicatorSpec macd = IndicatorSpec.of(IndicatorType.MACD);
        IndicatorSignal signal = new IndicatorSignal();
        assertEquals(NOTHING, signal.next(new IndicatorResult(macd, List.of(line("macd", -1), line("signal", 0)), 0), candles(100)));
        assertEquals(Optional.of(Direction.UP), signal.next(new IndicatorResult(macd, List.of(line("macd", 1), line("signal", 0)), 0), candles(100)));
        assertTrue(IndicatorSignal.kind(IndicatorType.ATR).isEmpty());
        assertEquals(NOTHING, new IndicatorSignal().next(result(IndicatorSpec.of(IndicatorType.ATR), "value", 1), candles(100)));
    }
}
