package com.aresstack.aitrader.analysis.timeframe;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * The timeframes of the multi-timeframe chart as a doubling ladder in powers of two: each step
 * covers twice the previous one, from the last trading day up to eight years. Ordered from the
 * longest to the shortest so a legend reads "8J 4J 2J 1J 6M 3M 6W 3W 1½W 1T". Each one has a
 * fixed spectrum colour that never changes with the theme or the selection: the warmer, the shorter.
 */
public enum Timeframe {
    EIGHT_YEARS("8J", "8 Jahre", Period.ofYears(8), AggregationPeriod.ONE_DAY, "#A560FF"),
    FOUR_YEARS("4J", "4 Jahre", Period.ofYears(4), AggregationPeriod.ONE_DAY, "#8A6CF7"),
    TWO_YEARS("2J", "2 Jahre", Period.ofYears(2), AggregationPeriod.ONE_DAY, "#6A7EEE"),
    ONE_YEAR("1J", "1 Jahr", Period.ofYears(1), AggregationPeriod.ONE_DAY, "#4A90E2"),
    SIX_MONTHS("6M", "6 Monate", Period.ofMonths(6), AggregationPeriod.ONE_DAY, "#26C6DA"),
    THREE_MONTHS("3M", "3 Monate", Period.ofMonths(3), AggregationPeriod.ONE_DAY, "#3DBE8B"),
    SIX_WEEKS("6W", "6 Wochen", Period.ofWeeks(6), AggregationPeriod.ONE_DAY, "#A3D63A"),
    THREE_WEEKS("3W", "3 Wochen", Period.ofWeeks(3), AggregationPeriod.ONE_HOUR, "#F5B700"),
    ONE_AND_HALF_WEEKS("1½W", "1½ Wochen", Period.ofDays(10), AggregationPeriod.FIFTEEN_MINUTES, "#FF8C42"),
    /** The last trading day: a few days are requested and trimmed to the latest session present. */
    ONE_DAY("1T", "Letzter Handelstag", null, AggregationPeriod.ONE_MINUTE, "#FF4A3D");

    /** Days requested for the last trading day so a weekend still yields a session; more come back in quarter hours. */
    private static final Period LAST_SESSION_LOOKBACK = Period.ofDays(4);

    private final String abbreviation;
    private final String label;
    private final Period span;
    private final AggregationPeriod period;
    private final String colour;

    Timeframe(String abbreviation, String label, Period span, AggregationPeriod period, String colour) {
        this.abbreviation = abbreviation;
        this.label = label;
        this.span = span;
        this.period = period;
        this.colour = colour;
    }

    public String abbreviation() {
        return abbreviation;
    }

    public String label() {
        return label;
    }

    public AggregationPeriod period() {
        return period;
    }

    /** True when the candles are finer than a day, i.e. a time of day matters. */
    public boolean intraday() {
        return period != AggregationPeriod.ONE_DAY;
    }

    /** Hex colour shared by every presentation layer. */
    public String colour() {
        return colour;
    }

    /**
     * The nominal length of the timeframe, which the horizontal axis is anchored to regardless
     * of how much history the provider delivers. Empty for the last trading day, whose width is
     * the session itself.
     */
    public Optional<Period> span() {
        return Optional.ofNullable(span);
    }

    /** Where this timeframe's axis begins when its right edge is at {@code end}; empty for the last trading day. */
    public Optional<Instant> nominalStart(Instant end, ZoneId zone) {
        return span().map(length -> end.atZone(zone).minus(length).toInstant());
    }

    /** History request that yields this timeframe's candles up to today. */
    public HistoryRequest request(LocalDate today) {
        return new HistoryRequest(today.minus(span == null ? LAST_SESSION_LOOKBACK : span), period);
    }

    /**
     * Reduce delivered candles to what the timeframe means. The last trading day keeps only the
     * candles of the latest session in the data, so a weekend still shows Friday instead of nothing.
     */
    public List<Candle> select(List<Candle> candles, ZoneId zone) {
        if (this != ONE_DAY || candles == null || candles.size() < 2) return candles == null ? List.of() : candles;
        LocalDate last = candles.get(candles.size() - 1).time().atZone(zone).toLocalDate();
        int first = candles.size() - 1;
        while (first > 0 && candles.get(first - 1).time().atZone(zone).toLocalDate().equals(last)) first--;
        return candles.subList(first, candles.size());
    }

    /** Longest first, i.e. the legend order. */
    public static List<Timeframe> longestFirst() {
        return List.of(values());
    }
}
