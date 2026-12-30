package demo.ui.fx.notify;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * When something happened, the way one says it: the time alone for today, with the day for anything older. Midnight of an
 * earlier day stands for a day of which no more is known, e.g. that of a date nobody was there for.
 */
public final class NoticeTimes {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.GERMAN);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMAN);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN);

    private NoticeTimes() {
    }

    /** "14:32", "gestern 14:32", "Montag 14:32", "12.11. 14:32"; of a day alone "gestern", "Montag", "12.11.". */
    public static String moment(Instant time, Instant now, ZoneId zone) {
        var then = time.atZone(zone);
        LocalDate today = now.atZone(zone).toLocalDate();
        LocalDate day = then.toLocalDate();
        if (day.equals(today)) return CLOCK.format(then);
        String named = day.equals(today.minusDays(1)) ? "gestern"
                : day.isBefore(today) && day.isAfter(today.minusDays(7)) ? WEEKDAY.format(then) : SHORT_DAY.format(then);
        return dayAlone(time, zone) ? named : named + " " + CLOCK.format(then);
    }

    private static boolean dayAlone(Instant time, ZoneId zone) {
        return time.equals(time.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant());
    }

    /** The time alone, for a list that names the day above; empty where only the day is known. */
    static String clock(Instant time, ZoneId zone) {
        return dayAlone(time, zone) ? "" : CLOCK.format(time.atZone(zone));
    }

    /** The heading above everything of one day: "Heute", "Gestern", "Montag, 28. Dezember". */
    static String day(LocalDate day, LocalDate today) {
        if (day.equals(today)) return "Heute";
        if (day.equals(today.minusDays(1))) return "Gestern";
        return WEEKDAY.format(day) + ", " + DAY.format(day);
    }
}
