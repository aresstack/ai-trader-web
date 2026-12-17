package demo.ui.fx;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

enum ChartRange {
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

    List<AggregationPeriod> periods() {
        return periods;
    }

    HistoryRequest request(LocalDate today, AggregationPeriod period) {
        if (!periods.contains(period)) throw new IllegalArgumentException("Unsupported history period.");
        return new HistoryRequest(today.minusDays(days).minusMonths(months).minusYears(years), period);
    }

    static String periodLabel(AggregationPeriod period) {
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
