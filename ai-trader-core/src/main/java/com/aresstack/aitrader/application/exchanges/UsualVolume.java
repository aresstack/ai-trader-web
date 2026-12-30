package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;

/**
 * How many pieces are usually traded at a venue until each time of the day: the average of its last trading days. The pieces of
 * today say nothing by themselves, because at ten in the morning half of a usual day is a lot and in the evening it is little.
 */
public final class UsualVolume {
    /** Trading days that make the average, and the fewest that do. */
    private static final int DAYS = 20, FEWEST = 5;
    /** Until this share of a day has usually been traded, a comparison means nothing. */
    private static final double TOO_EARLY = 0.02;
    private static final double MUCH_MORE = 1.8, MORE = 1.25, LESS = 0.75, MUCH_LESS = 0.4;

    private final ZoneId zone;
    private final double minutes;
    /** Pieces usually traded in each part of a day, from midnight on. */
    private final double[] parts;

    private UsualVolume(ZoneId zone, double minutes, double[] parts) {
        this.zone = zone;
        this.minutes = minutes;
        this.parts = parts;
    }

    /**
     * @param candles of an hour or less, the oldest first
     * @param zone    the one in which the venue counts its days
     * @param before  the running trading day, which is not part of the average
     */
    public static Optional<UsualVolume> of(List<Candle> candles, AggregationPeriod period, ZoneId zone, LocalDate before) {
        TreeMap<LocalDate, double[]> days = new TreeMap<>();
        double minutes = period.length().toMinutes();
        int count = (int) Math.ceil(24 * 60 / minutes);
        for (Candle candle : candles) {
            LocalDate day = LocalDate.ofInstant(candle.time(), zone);
            if (!day.isBefore(before) || candle.volume() == null || candle.volume().signum() <= 0) continue;
            int part = (int) (minute(LocalTime.ofInstant(candle.time(), zone)) / minutes);
            days.computeIfAbsent(day, ignored -> new double[count])[part] += candle.volume().doubleValue();
        }
        while (days.size() > DAYS) days.pollFirstEntry();
        if (days.size() < FEWEST) return Optional.empty();
        double[] parts = new double[count];
        for (double[] day : days.values()) for (int k = 0; k < count; k++) parts[k] += day[k] / days.size();
        return Optional.of(new UsualVolume(zone, minutes, parts));
    }

    private static double minute(LocalTime time) {
        return time.toSecondOfDay() / 60.0;
    }

    /** Pieces usually traded on a whole day. */
    public BigDecimal day() {
        return pieces(until(24 * 60));
    }

    /** Pieces usually traded until this time of a trading day. */
    public BigDecimal until(Instant moment) {
        return pieces(until(minute(LocalTime.ofInstant(moment, zone))));
    }

    private double until(double minute) {
        double sum = 0;
        for (int k = 0; k < parts.length && k * minutes < minute; k++) sum += parts[k] * Math.min(1, (minute - k * minutes) / minutes);
        return sum;
    }

    private static BigDecimal pieces(double count) {
        return BigDecimal.valueOf(count).setScale(0, RoundingMode.HALF_UP);
    }

    /**
     * How many times as much as usual has been traded; empty in the first minutes of a day.
     *
     * @param moment a time of the running trading day, or null for a day that is over
     */
    public OptionalDouble times(BigDecimal traded, Instant moment) {
        double usual = moment == null ? until(24 * 60) : until(minute(LocalTime.ofInstant(moment, zone)));
        return traded == null || usual <= 0 || usual < until(24 * 60) * TOO_EARLY ? OptionalDouble.empty() : OptionalDouble.of(traded.doubleValue() / usual);
    }

    /** In words behind the number of pieces: "doppelt so viel wie üblich", "wie üblich", "viel weniger als üblich". */
    public static String words(double times) {
        return times >= MUCH_MORE ? QuoteText.times(times) + " so viel wie üblich" : times > MORE ? "mehr als üblich" : times >= LESS ? "wie üblich"
                : times >= MUCH_LESS ? "weniger als üblich" : "viel weniger als üblich";
    }
}
