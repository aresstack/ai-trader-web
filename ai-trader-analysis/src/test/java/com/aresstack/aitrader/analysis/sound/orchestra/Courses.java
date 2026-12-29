package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntToDoubleFunction;

/** Designed price courses for the tests of the music: no chance in them, every wobble is written down. */
final class Courses {
    static final Instant START = Instant.parse("2020-01-01T08:00:00Z");

    private Courses() {
    }

    /** Candles one period apart whose closes follow the design; open is the close before, high and low reach a little beyond. */
    static List<Candle> candles(int count, long periodSeconds, long volume, IntToDoubleFunction close) {
        List<Candle> candles = new ArrayList<>();
        double before = close.applyAsDouble(0);
        for (int i = 0; i < count; i++) {
            double now = close.applyAsDouble(i);
            double high = Math.max(before, now) * 1.0005, low = Math.min(before, now) * 0.9995;
            candles.add(new Candle(START.plusSeconds(periodSeconds * i), BigDecimal.valueOf(before), BigDecimal.valueOf(high),
                    BigDecimal.valueOf(low), BigDecimal.valueOf(now), volume));
            before = now;
        }
        return candles;
    }

    /** A steady rise with a small regular wobble, as a share that runs as it always does. */
    static IntToDoubleFunction rising(double start, double perStep) {
        return i -> start * Math.exp(perStep * i) * (1 + 0.004 * Math.sin(i * 0.9) + 0.002 * Math.sin(i * 2.3));
    }

    static double[] closes(List<Candle> candles) {
        double[] closes = new double[candles.size()];
        for (int i = 0; i < closes.length; i++) closes[i] = candles.get(i).close().doubleValue();
        return closes;
    }
}
