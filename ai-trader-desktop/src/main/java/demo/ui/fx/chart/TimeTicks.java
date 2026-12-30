package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.Candle;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Choose time-axis labels for an index-based (trading time) axis. */
final class TimeTicks {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yy");

    /** Distances of the labels within a day, in seconds; each divides the day, so they stand at full hours, half hours and so on. */
    private static final int[] STEPS = {1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 10800, 14400, 21600, 43200};

    /** One label at a candle index; {@code newDay} marks the first candle of a session day. */
    record Tick(int index, String label, boolean newDay) {
    }

    private TimeTicks() {
    }

    static List<Tick> select(List<Candle> candles, int first, int count, double candleWidth,
                             double minimumSpacing, boolean daily, ZoneId zone) {
        return select(candles, first, count, candleWidth, minimumSpacing, daily, zone, false);
    }

    static List<Tick> select(List<Candle> candles, int first, int count, double candleWidth,
                             double minimumSpacing, boolean daily, ZoneId zone, boolean seconds) {
        List<Tick> ticks = new ArrayList<>();
        if (count <= 0 || candleWidth <= 0) return ticks;
        int every = Math.max(1, (int) Math.ceil(minimumSpacing / candleWidth));
        int step = daily ? 0 : step(candles, first, count, every);
        int lastLabelled = first - every;
        LocalDate previousDay = null;
        int previousPart = -1;
        for (int i = first; i < first + count; i++) {
            ZonedDateTime time = candles.get(i).time().atZone(zone);
            boolean newDay = previousDay != null && !time.toLocalDate().equals(previousDay);
            previousDay = time.toLocalDate();
            int part = step == 0 ? i : time.toLocalTime().toSecondOfDay() / step;
            boolean round = part != previousPart;
            previousPart = part;
            if (newDay && !daily) {
                // Prefer the session start over a nearby time label.
                dropCrowdedLabel(ticks, i, every);
                ticks.add(new Tick(i, label(time, false, true, seconds), true));
                lastLabelled = i;
            } else if (round && i - lastLabelled >= every) {
                ticks.add(new Tick(i, label(time, daily, ticks.isEmpty(), seconds), false));
                lastLabelled = i;
            }
        }
        return ticks;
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

    private static String label(ZonedDateTime time, boolean daily, boolean showDay, boolean seconds) {
        if (daily) return DATE.format(time);
        return showDay ? DAY.format(time) + " " + (seconds ? SECOND : TIME).format(time) : (seconds ? SECOND : TIME).format(time);
    }
}
