package demo.ui.fx.notify;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** When something happened, the way one says it: the time alone for today, with the day for anything older. */
public final class NoticeTimes {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.GERMAN);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMAN);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN);

    private NoticeTimes() {
    }

    /** "14:32", "gestern 14:32", "Montag 14:32", "12.11. 14:32". */
    public static String moment(Instant time, Instant now, ZoneId zone) {
        var then = time.atZone(zone);
        LocalDate today = now.atZone(zone).toLocalDate();
        String clock = CLOCK.format(then);
        LocalDate day = then.toLocalDate();
        if (day.equals(today)) return clock;
        if (day.equals(today.minusDays(1))) return "gestern " + clock;
        if (day.isBefore(today) && day.isAfter(today.minusDays(7))) return WEEKDAY.format(then) + " " + clock;
        return SHORT_DAY.format(then) + " " + clock;
    }

    static String clock(Instant time, ZoneId zone) {
        return CLOCK.format(time.atZone(zone));
    }

    /** The heading above everything of one day: "Heute", "Gestern", "Montag, 28. Dezember". */
    static String day(LocalDate day, LocalDate today) {
        if (day.equals(today)) return "Heute";
        if (day.equals(today.minusDays(1))) return "Gestern";
        return WEEKDAY.format(day) + ", " + DAY.format(day);
    }
}
