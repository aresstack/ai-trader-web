package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.Candle;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Choose time-axis labels for an index-based (trading time) axis.
 *
 * <p>Every trading day carries its date where it begins, and so does the first label in view, so an older day is not
 * taken for today. A day is one of the venue: an evening in New York belongs to it after midnight here, too.
 */
final class TimeTicks {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("ccc dd.MM.", Locale.GERMAN);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yy");

    /** Distances of the labels within a day, in seconds; each divides the day, so they stand at full hours, half hours and so on. */
    private static final int[] STEPS = {1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 10800, 14400, 21600, 43200};
    /** Room of a date alone, and of a date with the time, as a part of what a label usually gets. */
    private static final double DATE_ROOM = 0.7;
    private static final double DATE_AND_TIME_ROOM = 1.3;

    /** One label at a candle index; {@code newDay} marks the first candle of a trading day, which has no label where there is no room for one. */
    record Tick(int index, String label, boolean newDay) {
    }

    private TimeTicks() {
    }

    static List<Tick> select(List<Candle> candles, int first, int count, double candleWidth,
                             double minimumSpacing, boolean daily, ZoneId zone) {
        return select(candles, first, count, candleWidth, minimumSpacing, daily, zone, false, time -> time.atZone(zone).toLocalDate());
    }

    /**
     * @param zone  the times are written in
     * @param dayOf the trading day at the venue a moment belongs to
     */
    static List<Tick> select(List<Candle> candles, int first, int count, double candleWidth, double minimumSpacing, boolean daily,
                             ZoneId zone, boolean seconds, Function<Instant, LocalDate> dayOf) {
        List<Tick> ticks = new ArrayList<>();
        if (count <= 0 || candleWidth <= 0) return ticks;
        int every = room(minimumSpacing, candleWidth);
        int step = daily ? 0 : step(candles, first, count, every);
        // From where on the next label has room.
        int free = first;
        int freeForDate = first;
        LocalDate previousDay = daily || first == 0 ? null : dayOf.apply(candles.get(first - 1).time());
        int previousPart = -1;
        for (int i = first; i < first + count; i++) {
            Instant start = candles.get(i).time();
            ZonedDateTime time = start.atZone(zone);
            if (daily) {
                if (i < free) continue;
                ticks.add(new Tick(i, DATE.format(time), false));
                free = i + every;
                continue;
            }
            LocalDate day = dayOf.apply(start);
            // Second candles begin somewhere within a day, all others with one.
            boolean begins = !day.equals(previousDay) && !(i == 0 && seconds);
            previousDay = day;
            int part = step == 0 ? i : time.toLocalTime().toSecondOfDay() / step;
            boolean round = part != previousPart;
            previousPart = part;
            if (begins) {
                boolean fits = i >= freeForDate;
                // Prefer the beginning of a day over a nearby time.
                if (fits) dropCrowdedLabel(ticks, i, every);
                ticks.add(new Tick(i, fits ? DAY.format(day) : "", i > first));
                if (!fits) continue;
                freeForDate = i + room(minimumSpacing * DATE_ROOM, candleWidth);
                free = i + every;
            } else if (round && i >= free) {
                boolean dated = ticks.isEmpty();
                String clock = (seconds ? SECOND : TIME).format(time);
                ticks.add(new Tick(i, dated ? DAY.format(day) + " " + clock : clock, false));
                free = i + (dated ? room(minimumSpacing * DATE_AND_TIME_ROOM, candleWidth) : every);
            }
        }
        return ticks;
    }

    private static int room(double pixels, double candleWidth) {
        return Math.max(1, (int) Math.ceil(pixels / candleWidth));
    }

    /** The shortest round step whose labels have room beside each other, in seconds. */
    private static int step(List<Candle> candles, int first, int count, int every) {
        long interval = Long.MAX_VALUE;
        for (int i = first + 1; i < first + count; i++) {
            long gap = candles.get(i).time().getEpochSecond() - candles.get(i - 1).time().getEpochSecond();
            if (gap > 0) interval = Math.min(interval, gap);
        }
        if (interval == Long.MAX_VALUE) return 0;
        for (int step : STEPS) if (step / interval >= every) return step;
        return STEPS[STEPS.length - 1];
    }

    private static void dropCrowdedLabel(List<Tick> ticks, int index, int every) {
        if (ticks.isEmpty()) return;
        Tick previous = ticks.get(ticks.size() - 1);
        if (!previous.newDay() && index - previous.index() < every) ticks.remove(ticks.size() - 1);
    }

    static String crosshairLabel(Candle candle, boolean daily, ZoneId zone) {
        return crosshairLabel(candle, daily, zone, false);
    }

    static String crosshairLabel(Candle candle, boolean daily, ZoneId zone, boolean seconds) {
        ZonedDateTime time = candle.time().atZone(zone);
        return daily ? DATE.format(time) : DATE.format(time) + " " + (seconds ? SECOND : TIME).format(time);
    }
}
