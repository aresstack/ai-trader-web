package demo.ui.fx.setup;

import com.aresstack.aitrader.application.backup.BackupState;
import com.aresstack.aitrader.application.backup.PartContent;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** How states are named for the user: "heute 09:12", "Mo 28.12. 09:01 · vor dem Zurückholen", "1,2 MB". */
public final class StateWords {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE dd.MM. HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter LONG_AGO = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.GERMANY);

    private StateWords() {
    }

    public static String when(Instant time, Instant now, ZoneId zone) {
        ZonedDateTime then = time.atZone(zone);
        LocalDate today = LocalDate.ofInstant(now, zone);
        if (then.toLocalDate().equals(today)) return "heute " + TIME.format(then);
        if (then.toLocalDate().equals(today.minusDays(1))) return "gestern " + TIME.format(then);
        // "Mo.", as the calendar writes it, stands badly before a date with dots.
        if (then.toLocalDate().isAfter(today.minusDays(200)) && !then.toLocalDate().isAfter(today)) return DAY.format(then).replaceFirst("\\.", "");
        return LONG_AGO.format(then);
    }

    /** The state as an entry of a choice: when it was made and what is special about it. */
    public static String entry(BackupState state, Instant now, ZoneId zone) {
        String text = when(state.created(), now, zone);
        if (state.reason() == BackupState.Reason.BEFORE_RESTORE) text += " · vor dem Zurückholen";
        return state.own() ? text : text + " · anderer Rechner";
    }

    /** How much there is of one kind of data; where nobody can say, when it was last changed. */
    public static String content(PartContent content, Instant now, ZoneId zone) {
        if (!content.summary().isEmpty()) return content.summary();
        return content.changed().equals(Instant.EPOCH) ? "vorhanden" : "geändert " + when(content.changed(), now, zone);
    }

    public static String size(long bytes) {
        if (bytes < 1 << 20) return Math.max(1, Math.round(bytes / 1024.0)) + " KB";
        return String.format(Locale.GERMANY, "%.1f MB", bytes / (1024.0 * 1024));
    }

    /** "1 Liste", "3 Listen"; nothing where there is none. */
    public static String amount(long number, String one, String many) {
        return number == 0 ? "" : String.format(Locale.GERMANY, "%,d %s", number, number == 1 ? one : many);
    }

    /** "2 Listen, 25 Werte": the amounts there are; "leer" when there is none. */
    public static String together(String... amounts) {
        String text = Stream.of(amounts).filter(amount -> !amount.isEmpty()).collect(Collectors.joining(", "));
        return text.isEmpty() ? "leer" : text;
    }
}
