package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;

import java.time.Duration;

/**
 * How far back the broker serves candles of one length. A longer question is not refused: it comes back in coarser
 * candles without a word. The broker's own client offers one-minute candles for today, five minutes up to three days,
 * quarter and half hours up to seven and hours up to fourteen, each from the beginning of that day. Answers seen in
 * the trading hours of 2026-12-28 fit to that: five minutes over 4.99 days came as quarter hours, one minute over
 * 5.02 days as well, quarter hours over 10.02 days as hours, and hours over 21 days as days.
 */
public final class HistoryReach {
    /** Second candles reach back this far; the provider delivers at most 4000 of them, counted from the start. */
    public static final Duration SECONDS = Duration.ofMinutes(30);
    /** A second chart asks anew this often, so its range never outgrows what the provider delivers. */
    public static final Duration SECONDS_RENEWAL = Duration.ofMinutes(20);
    /** The end of the day that has begun. */
    private static final Duration DAY_BEGUN = Duration.ofHours(23);

    private HistoryReach() {
    }

    /** Whole days before today from whose beginning on the candles come as asked for, proven by the broker's own client. */
    public static int days(AggregationPeriod period) {
        return switch (period) {
            case ONE_SECOND, ONE_MINUTE -> 0;
            case FIVE_MINUTES -> 3;
            case FIFTEEN_MINUTES, THIRTY_MINUTES -> 7;
            case ONE_HOUR -> 14;
            case ONE_DAY -> 3650;
        };
    }

    /** The longest range that is still worth trying; for one-minute candles only the upper end is known. */
    public static Duration longest(AggregationPeriod period) {
        return switch (period) {
            case ONE_SECOND -> SECONDS;
            case ONE_MINUTE -> Duration.ofDays(4).plus(DAY_BEGUN);
            default -> Duration.ofDays(days(period)).plus(DAY_BEGUN);
        };
    }
}
