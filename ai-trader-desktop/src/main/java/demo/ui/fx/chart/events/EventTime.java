package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.EventWindow;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** When something happened, for the marks of a chart: in German time and only as exactly as it is documented. */
final class EventTime {
    static final ZoneId ZONE = GermanMoment.ZONE;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("ccc dd.MM.", Locale.GERMANY);
    private static final DateTimeFormatter DAY_OF_YEAR = DateTimeFormatter.ofPattern("ccc dd.MM.yyyy", Locale.GERMANY);

    private EventTime() {
    }

    /** "Di 29.12.", with the year when it is another one than today's. */
    static String day(LocalDate day, LocalDate today) {
        return (day.getYear() == today.getYear() ? DAY : DAY_OF_YEAR).format(day);
    }

    /** "Di 29.12., 14:30 Uhr". */
    static String when(Instant time, LocalDate today) {
        ZonedDateTime german = time.atZone(ZONE);
        return day(german.toLocalDate(), today) + ", " + GermanMoment.clock(german.toLocalTime()) + " Uhr";
    }

    /** "Di 29.12., nach Börsenschluss (ab 22:00 Uhr)"; the day alone where nothing more is documented. */
    static String when(GermanMoment moment, LocalDate today) {
        String time = moment.phrase();
        return day(moment.day(), today) + (time.isEmpty() ? "" : ", " + (time.startsWith("um ") ? time.substring(3) : time));
    }

    /**
     * The moment from which on a price can answer: the opening for what was published before it, the close for what came
     * after it, otherwise the documented time or the beginning of the day.
     */
    static Instant answerable(EventTiming timing) {
        EventWindow window = timing.window().orElseThrow(() -> new IllegalArgumentException("undated"));
        return timing.exactTime() == null && timing.phase() == MarketPhase.BEFORE_OPEN ? window.latest() : window.earliest();
    }

    static Instant startOf(LocalDate day) {
        return day.atStartOfDay(ZONE).toInstant();
    }

    static LocalDate dayOf(Instant time) {
        return time.atZone(ZONE).toLocalDate();
    }
}
