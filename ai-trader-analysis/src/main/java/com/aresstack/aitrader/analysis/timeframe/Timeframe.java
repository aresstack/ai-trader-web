package com.aresstack.aitrader.analysis.timeframe;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoryRequest;

import java.time.LocalDate;
import java.util.List;

/**
 * The timeframes of the multi-timeframe chart, ordered from the longest to the shortest so a
 * legend reads "5J 1J 3M 1M 1W 1T". Each one has a fixed colour that never changes with the
 * theme or with the selection: the warmer the colour, the shorter the period.
 */
public enum Timeframe {
    FIVE_YEARS("5J", "5 Jahre", ChartRange.FIVE_YEARS, AggregationPeriod.ONE_DAY, "#9B6BFF"),
    ONE_YEAR("1J", "1 Jahr", ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY, "#4A90E2"),
    THREE_MONTHS("3M", "3 Monate", ChartRange.THREE_MONTHS, AggregationPeriod.ONE_DAY, "#26C6DA"),
    ONE_MONTH("1M", "1 Monat", ChartRange.THIRTY_DAYS, AggregationPeriod.ONE_DAY, "#3DBE8B"),
    ONE_WEEK("1W", "1 Woche", ChartRange.SEVEN_DAYS, AggregationPeriod.FIFTEEN_MINUTES, "#F5B700"),
    ONE_DAY("1T", "1 Tag", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE, "#FF6B4A");

    private final String abbreviation;
    private final String label;
    private final ChartRange range;
    private final AggregationPeriod period;
    private final String colour;

    Timeframe(String abbreviation, String label, ChartRange range, AggregationPeriod period, String colour) {
        this.abbreviation = abbreviation;
        this.label = label;
        this.range = range;
        this.period = period;
        this.colour = colour;
    }

    public String abbreviation() {
        return abbreviation;
    }

    public String label() {
        return label;
    }

    public ChartRange range() {
        return range;
    }

    public AggregationPeriod period() {
        return period;
    }

    /** Hex colour shared by every presentation layer. */
    public String colour() {
        return colour;
    }

    /** History request that yields this timeframe's candles up to today. */
    public HistoryRequest request(LocalDate today) {
        return range.request(today, period);
    }

    /** Longest first, i.e. the legend order. */
    public static List<Timeframe> longestFirst() {
        return List.of(values());
    }
}
