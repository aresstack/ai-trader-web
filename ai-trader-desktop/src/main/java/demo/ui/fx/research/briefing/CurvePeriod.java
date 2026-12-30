package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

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

    LocalDate from(LocalDate today) {
        return today.minusMonths(months);
    }

    /**
     * The part of the points this period shows. Before the exchange opens more days are asked for, so that there is
     * something to see; a single day is then the last one with a course, not the first price of a new one.
     *
     * @param hours of the venue; trading in America runs past midnight here and is still the same day
     */
    List<PriceCurve.Point> cut(List<PriceCurve.Point> points, VenueHours hours) {
        if (points.isEmpty() || daily()) return points;
        int end = points.size(), first = end - 1;
        if (this == DAY) {
            while (true) {
                LocalDate day = hours.dateOf(points.get(end - 1).time());
                first = end - 1;
                while (first > 0 && hours.dateOf(points.get(first - 1).time()).equals(day)) first--;
                if (end - first > 1 || first == 0) break;
                end = first;
            }
        } else {
            Instant from = points.getLast().time().minus(Duration.ofDays(7));
            while (first > 0 && points.get(first - 1).time().isAfter(from)) first--;
        }
        return points.subList(first, end);
    }

    static CurvePeriod named(String name) {
        return Arrays.stream(values()).filter(period -> period.name().equalsIgnoreCase(name)).findFirst().orElse(DAY);
    }
}
