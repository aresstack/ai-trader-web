package com.aresstack.aitrader.analysis.timeframe;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * The timeframes of the multi-timeframe chart as a doubling ladder: each step covers roughly
 * twice the previous one, from the last trading day up to five years. Ordered from the longest
 * to the shortest so a legend reads "5J 2½J 1J 6M 3M 6W 3W 1½W 1T". Each one has a fixed
 * spectrum colour that never changes with the theme or the selection: the warmer, the shorter.
 */
public enum Timeframe {
    FIVE_YEARS("5J", "5 Jahre", today -> today.minusYears(5), AggregationPeriod.ONE_DAY, "#9B6BFF"),
    TWO_AND_HALF_YEARS("2½J", "2½ Jahre", today -> today.minusMonths(30), AggregationPeriod.ONE_DAY, "#6F7BF7"),
    ONE_YEAR("1J", "1 Jahr", today -> today.minusYears(1), AggregationPeriod.ONE_DAY, "#4A90E2"),
    SIX_MONTHS("6M", "6 Monate", today -> today.minusMonths(6), AggregationPeriod.ONE_DAY, "#26C6DA"),
    THREE_MONTHS("3M", "3 Monate", today -> today.minusMonths(3), AggregationPeriod.ONE_DAY, "#3DBE8B"),
    SIX_WEEKS("6W", "6 Wochen", today -> today.minusWeeks(6), AggregationPeriod.ONE_DAY, "#A3D63A"),
    THREE_WEEKS("3W", "3 Wochen", today -> today.minusWeeks(3), AggregationPeriod.ONE_HOUR, "#F5B700"),
    ONE_AND_HALF_WEEKS("1½W", "1½ Wochen", today -> today.minusDays(10), AggregationPeriod.FIFTEEN_MINUTES, "#FF8C42"),
    /** The last trading day: a few days are requested and trimmed to the latest session present. */
    ONE_DAY("1T", "Letzter Handelstag", today -> today.minusDays(6), AggregationPeriod.ONE_MINUTE, "#FF4A3D");

    private final String abbreviation;
    private final String label;
    private final UnaryOperator<LocalDate> start;
    private final AggregationPeriod period;
    private final String colour;

    Timeframe(String abbreviation, String label, UnaryOperator<LocalDate> start, AggregationPeriod period, String colour) {
        this.abbreviation = abbreviation;
        this.label = label;
        this.start = start;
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

    /** History request that yields this timeframe's candles up to today. */
    public HistoryRequest request(LocalDate today) {
        return new HistoryRequest(start.apply(today), period);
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
