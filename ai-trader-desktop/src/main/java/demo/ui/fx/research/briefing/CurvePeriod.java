package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;

import java.time.LocalDate;
import java.util.Arrays;

/** How far back the small curve in the head of the page reaches. */
enum CurvePeriod {
    DAY("1 Tag", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE, 0),
    WEEK("1 Woche", ChartRange.SEVEN_DAYS, AggregationPeriod.THIRTY_MINUTES, 0),
    MONTH("1 Monat", ChartRange.THIRTY_DAYS, AggregationPeriod.ONE_DAY, 1),
    HALF_YEAR("6 Monate", ChartRange.SIX_MONTHS, AggregationPeriod.ONE_DAY, 6),
    YEAR("1 Jahr", ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY, 12),
    FIVE_YEARS("5 Jahre", ChartRange.FIVE_YEARS, AggregationPeriod.ONE_DAY, 60);

    private final String label;
    private final ChartRange range;
    private final AggregationPeriod step;
    private final int months;

    CurvePeriod(String label, ChartRange range, AggregationPeriod step, int months) {
        this.label = label;
        this.range = range;
        this.step = step;
        this.months = months;
    }

    String label() {
        return label;
    }

    ChartRange range() {
        return range;
    }

    AggregationPeriod step() {
        return step;
    }

    /** Whether daily prices are enough to draw it; those are kept on this computer. */
    boolean daily() {
        return months > 0;
    }

    /** The first day of the months and years, counted back from the last trading day. */
    LocalDate from(LocalDate last) {
        return last.minusMonths(months);
    }

    static CurvePeriod named(String name) {
        return Arrays.stream(values()).filter(period -> period.name().equalsIgnoreCase(name)).findFirst().orElse(DAY);
    }
}
