package com.aresstack.aitrader.domain;


import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public enum ChartRange {
    TODAY("Heute", 0, 0, 0, AggregationPeriod.ONE_SECOND, AggregationPeriod.ONE_MINUTE,
            AggregationPeriod.FIVE_MINUTES, AggregationPeriod.FIFTEEN_MINUTES,
            AggregationPeriod.THIRTY_MINUTES, AggregationPeriod.ONE_HOUR),
    THREE_DAYS("3 Tage", 3, 0, 0, AggregationPeriod.FIVE_MINUTES,
            AggregationPeriod.FIFTEEN_MINUTES, AggregationPeriod.THIRTY_MINUTES,
            AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    FIVE_DAYS("5 Tage", 5, 0, 0, AggregationPeriod.FIVE_MINUTES,
            AggregationPeriod.FIFTEEN_MINUTES, AggregationPeriod.THIRTY_MINUTES,
            AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    SEVEN_DAYS("7 Tage", 7, 0, 0, AggregationPeriod.FIFTEEN_MINUTES,
            AggregationPeriod.THIRTY_MINUTES, AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    TEN_DAYS("10 Tage", 10, 0, 0, AggregationPeriod.FIFTEEN_MINUTES,
            AggregationPeriod.THIRTY_MINUTES, AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    FOURTEEN_DAYS("14 Tage", 14, 0, 0, AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY),
    THIRTY_DAYS("30 Tage", 30, 0, 0, AggregationPeriod.ONE_DAY),
    THREE_MONTHS("3 Monate", 0, 3, 0, AggregationPeriod.ONE_DAY),
    SIX_MONTHS("6 Monate", 0, 6, 0, AggregationPeriod.ONE_DAY),
    ONE_YEAR("1 Jahr", 0, 0, 1, AggregationPeriod.ONE_DAY),
    FIVE_YEARS("5 Jahre", 0, 0, 5, AggregationPeriod.ONE_DAY),
    TEN_YEARS("10 Jahre", 0, 0, 10, AggregationPeriod.ONE_DAY);

    private final String label;
    private final int days;
    private final int months;
    private final int years;
    private final List<AggregationPeriod> periods;

    ChartRange(String label, int days, int months, int years, AggregationPeriod... periods) {
        this.label = label;
        this.days = days;
        this.months = months;
        this.years = years;
        this.periods = Collections.unmodifiableList(Arrays.asList(periods));
    }

    public List<AggregationPeriod> periods() {
        return periods;
    }

    public HistoryRequest request(LocalDate today, AggregationPeriod period) {
        if (!periods.contains(period)) throw new IllegalArgumentException("Unsupported history period.");
        return new HistoryRequest(today.minusDays(days).minusMonths(months).minusYears(years), period);
    }

    /** Second candles reach back this far; the provider delivers at most 4000 of them, counted from the start. */
    public static final java.time.Duration SECONDS_WINDOW = java.time.Duration.ofMinutes(30);
    /** A second chart asks anew this often, so its range never outgrows what the provider delivers. */
    public static final java.time.Duration SECONDS_RENEWAL = java.time.Duration.ofMinutes(20);

    /**
     * The request as of now. The provider measures a range from its start to now and answers one
     * that is too long for the period with coarser candles (five-minute candles over more than
     * five days come as quarter hours) or, for seconds, with only the oldest part. So second
     * candles start {@link #SECONDS_WINDOW} ago, and intraday candles over several days start
     * exactly that many days ago instead of at the beginning of that day. Everything else keeps
     * the calendar day.
     */
    public HistoryRequest request(java.time.Instant now, java.time.ZoneId zone, AggregationPeriod period) {
        if (!periods.contains(period)) throw new IllegalArgumentException("Unsupported history period.");
        if (period == AggregationPeriod.ONE_SECOND) return HistoryRequest.from(now.minus(SECONDS_WINDOW), zone, period);
        if (period != AggregationPeriod.ONE_DAY && days > 0) {
            return HistoryRequest.from(now.minus(java.time.Duration.ofDays(days)).plus(java.time.Duration.ofMinutes(10)), zone, period);
        }
        return request(now.atZone(zone).toLocalDate(), period);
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
