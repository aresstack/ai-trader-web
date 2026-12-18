package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;

import java.util.List;

/** Short labels for the chart footer; the long forms stay in menus and tooltips. */
public final class ChartLabels {
    /** Ranges offered as one-click pills; the rest sits in the settings menu. */
    public static final List<ChartRange> QUICK_RANGES = List.of(ChartRange.TODAY, ChartRange.FIVE_DAYS,
            ChartRange.THIRTY_DAYS, ChartRange.THREE_MONTHS, ChartRange.SIX_MONTHS, ChartRange.ONE_YEAR,
            ChartRange.FIVE_YEARS);

    private ChartLabels() {
    }

    public static String range(ChartRange range) {
        return switch (range) {
            case TODAY -> "1T";
            case THREE_DAYS -> "3T";
            case FIVE_DAYS -> "5T";
            case SEVEN_DAYS -> "7T";
            case TEN_DAYS -> "10T";
            case FOURTEEN_DAYS -> "14T";
            case THIRTY_DAYS -> "1M";
            case THREE_MONTHS -> "3M";
            case SIX_MONTHS -> "6M";
            case ONE_YEAR -> "1J";
            case FIVE_YEARS -> "5J";
            case TEN_YEARS -> "10J";
        };
    }

    public static String period(AggregationPeriod period) {
        if (period == null) return "";
        return switch (period) {
            case ONE_SECOND -> "1 s";
            case ONE_MINUTE -> "1 min";
            case FIVE_MINUTES -> "5 min";
            case FIFTEEN_MINUTES -> "15 min";
            case THIRTY_MINUTES -> "30 min";
            case ONE_HOUR -> "1 h";
            case ONE_DAY -> "1 Tag";
        };
    }
}
