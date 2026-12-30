package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
     * The part of the points this period shows. A provider may answer with more days than asked for, so that there is
     * something to see before the exchange opens; a single day is then the last one that was traded.
     */
    List<PriceCurve.Point> cut(List<PriceCurve.Point> points, ZoneId zone) {
        if (points.isEmpty() || daily()) return points;
        int first = points.size() - 1;
        if (this == DAY) {
            while (first > 0 && !night(points.get(first - 1).time(), points.get(first).time(), zone)) first--;
        } else {
            Instant from = points.getLast().time().minus(Duration.ofDays(7));
            while (first > 0 && points.get(first - 1).time().isAfter(from)) first--;
        }
        return points.subList(first, points.size());
    }

    /** Whether the exchange was closed in between; trading in America may run past midnight here. */
    private static boolean night(Instant before, Instant after, ZoneId zone) {
        Duration pause = Duration.between(before, after);
        boolean otherDay = !before.atZone(zone).toLocalDate().equals(after.atZone(zone).toLocalDate());
        return pause.compareTo(otherDay ? Duration.ofHours(5) : Duration.ofHours(7)) > 0;
    }

    static CurvePeriod named(String name) {
        return Arrays.stream(values()).filter(period -> period.name().equalsIgnoreCase(name)).findFirst().orElse(DAY);
    }
}
