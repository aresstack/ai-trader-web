package com.aresstack.aitrader.application.ideas;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

/**
 * When the ideas are worked out anew without anybody asking: before Xetra opens, before New York opens, and after
 * each of the two has closed and its daily prices stand. Whoever was not running at one of these times catches up
 * at once.
 */
public final class IdeaSchedule {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final List<LocalTime> TIMES = List.of(LocalTime.of(8, 30), LocalTime.of(15, 0), LocalTime.of(18, 15), LocalTime.of(22, 45));

    private IdeaSchedule() {
    }

    /** Whether one of the times has passed since the ideas were worked out last; {@code null} for never. */
    public static boolean due(Instant computedAt, Instant now) {
        return computedAt == null || computedAt.isBefore(latest(now));
    }

    /** The newest of these times that is not in the future. */
    static Instant latest(Instant now) {
        LocalDate day = LocalDate.ofInstant(now, BERLIN);
        while (true) {
            if (tradingDay(day)) {
                for (int i = TIMES.size() - 1; i >= 0; i--) {
                    Instant time = day.atTime(TIMES.get(i)).atZone(BERLIN).toInstant();
                    if (!time.isAfter(now)) return time;
                }
            }
            day = day.minusDays(1);
        }
    }

    private static boolean tradingDay(LocalDate day) {
        return MarketDays.of("de").tradingDay(day) || MarketDays.of("us").tradingDay(day);
    }
}
