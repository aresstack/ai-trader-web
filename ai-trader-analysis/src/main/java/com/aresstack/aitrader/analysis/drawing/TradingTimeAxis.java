package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Compressed trading-time axis: maps an instant to a fractional candle index and back.
 *
 * <p>Candle {@code i} starts at its time and lasts one period. Inside a candle the index grows
 * linearly; a gap without trading (night, weekend) has no width, so a time in the gap maps to the
 * start of the next candle. Before the first and after the last candle the axis continues with one
 * index per period, which keeps drawings that reach into the future or past in place.
 *
 * <p>The same instant maps to a different index in a different interval, so a drawing keeps its
 * position in time when the interval changes.
 */
public final class TradingTimeAxis {
    private final long[] times;
    private final long period;

    public TradingTimeAxis(List<Instant> candleTimes, Duration period) {
        Objects.requireNonNull(candleTimes, "candleTimes");
        if (period == null || period.isZero() || period.isNegative()) throw new IllegalArgumentException("Period must be positive.");
        this.period = period.toMillis();
        this.times = candleTimes.stream().mapToLong(Instant::toEpochMilli).toArray();
        for (int i = 1; i < times.length; i++) {
            if (times[i] <= times[i - 1]) throw new IllegalArgumentException("Candle times must be strictly increasing.");
        }
    }

    public static TradingTimeAxis of(List<Candle> candles, AggregationPeriod period) {
        return new TradingTimeAxis(candles.stream().map(Candle::time).toList(), duration(period));
    }

    public static Duration duration(AggregationPeriod period) {
        return switch (period == null ? AggregationPeriod.ONE_DAY : period) {
            case ONE_SECOND -> Duration.ofSeconds(1);
            case ONE_MINUTE -> Duration.ofMinutes(1);
            case FIVE_MINUTES -> Duration.ofMinutes(5);
            case FIFTEEN_MINUTES -> Duration.ofMinutes(15);
            case THIRTY_MINUTES -> Duration.ofMinutes(30);
            case ONE_HOUR -> Duration.ofHours(1);
            case ONE_DAY -> Duration.ofDays(1);
        };
    }

    public int size() {
        return times.length;
    }

    public double index(Instant time) {
        if (times.length == 0) return 0;
        long millis = time.toEpochMilli();
        if (millis < times[0]) return (double) (millis - times[0]) / period;
        int found = Arrays.binarySearch(times, millis);
        int i = found >= 0 ? found : -found - 2;
        if (i >= times.length - 1) return i + (double) (millis - times[i]) / period;
        long span = span(i);
        return i + Math.min(1, (double) (millis - times[i]) / span);
    }

    public Instant time(double index) {
        if (times.length == 0) return Instant.EPOCH;
        if (index < 0) return Instant.ofEpochMilli(times[0] + Math.round(index * period));
        int last = times.length - 1;
        if (index >= last) return Instant.ofEpochMilli(times[last] + Math.round((index - last) * period));
        int i = (int) Math.floor(index);
        return Instant.ofEpochMilli(times[i] + Math.round((index - i) * span(i)));
    }

    private long span(int i) {
        return Math.min(period, times[i + 1] - times[i]);
    }
}
