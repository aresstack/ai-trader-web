package com.aresstack.aitrader.domain;

import java.time.Period;
import java.util.List;

/**
 * How much a chart shows. A range of days counts trading days back from the last one that has prices, the longer
 * ranges begin a month or a year before it; no range goes by the clock. {@code ChartSpan} turns a range into a
 * question to the provider and picks from the answer what belongs to it.
 */
public enum ChartRange {
    /** The last trading day until the new one has its first price, from then on only the new one. */
    TODAY("Heute", 1, Period.ZERO, AggregationPeriod.ONE_SECOND, AggregationPeriod.ONE_MINUTE,
            AggregationPeriod.FIVE_MINUTES, AggregationPeriod.FIFTEEN_MINUTES,
            AggregationPeriod.THIRTY_MINUTES, AggregationPeriod.ONE_HOUR),
    THREE_DAYS("3 Tage", 3, Period.ZERO, AggregationPeriod.FIVE_MINUTES,
            AggregationPeriod.FIFTEEN_MINUTES, AggregationPeriod.THIRTY_MINUTES,
            AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    FIVE_DAYS("5 Tage", 5, Period.ZERO, AggregationPeriod.FIFTEEN_MINUTES, AggregationPeriod.THIRTY_MINUTES,
            AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    SEVEN_DAYS("7 Tage", 7, Period.ZERO, AggregationPeriod.FIFTEEN_MINUTES,
            AggregationPeriod.THIRTY_MINUTES, AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    TEN_DAYS("10 Tage", 10, Period.ZERO, AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    FOURTEEN_DAYS("14 Tage", 14, Period.ZERO, AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    THIRTY_DAYS("1 Monat", 0, Period.ofMonths(1), AggregationPeriod.ONE_DAY),
    THREE_MONTHS("3 Monate", 0, Period.ofMonths(3), AggregationPeriod.ONE_DAY),
    SIX_MONTHS("6 Monate", 0, Period.ofMonths(6), AggregationPeriod.ONE_DAY),
    ONE_YEAR("1 Jahr", 0, Period.ofYears(1), AggregationPeriod.ONE_DAY),
    FIVE_YEARS("5 Jahre", 0, Period.ofYears(5), AggregationPeriod.ONE_DAY),
    TEN_YEARS("10 Jahre", 0, Period.ofYears(10), AggregationPeriod.ONE_DAY);

    /** What a new chart shows until the user chooses otherwise: today in one-minute candles. */
    public static final ChartRange DEFAULT = TODAY;
    public static final AggregationPeriod DEFAULT_PERIOD = AggregationPeriod.ONE_MINUTE;

    private final String label;
    private final int tradingDays;
    private final Period span;
    private final List<AggregationPeriod> periods;

    ChartRange(String label, int tradingDays, Period span, AggregationPeriod... periods) {
        this.label = label;
        this.tradingDays = tradingDays;
        this.span = span;
        this.periods = List.of(periods);
    }

    public List<AggregationPeriod> periods() {
        return periods;
    }

    /** How many trading days the range shows, the last one included; 0 for a range of months or years. */
    public int tradingDays() {
        return tradingDays;
    }

    /** How long before the last trading day a range of months or years begins; zero for a range of days. */
    public Period span() {
        return span;
    }

    public static String periodLabel(AggregationPeriod period) {
        if (period == null) return "";
        return switch (period) {
            case ONE_SECOND -> "1 Sekunde";
            case ONE_MINUTE -> "1 Minute";
            case FIVE_MINUTES -> "5 Minuten";
            case FIFTEEN_MINUTES -> "15 Minuten";
            case THIRTY_MINUTES -> "30 Minuten";
            case ONE_HOUR -> "1 Stunde";
            case ONE_DAY -> "1 Tag";
        };
    }

    @Override public String toString() { return label; }
}
