package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Optional;

/** When to be reminded of a date: early enough to still act on it. */
public enum ReminderTime {
    /** The opening of the last session in New York before the date is known: whoever wants out has that evening. */
    LAST_SESSION("Beginn des letzten Handelstags davor") {
        @Override ZonedDateTime moment(CalendarItem item) {
            GermanMoment moment = item.moment();
            boolean sameDay = moment.slot() == DaySlot.AFTER_CLOSE || moment.slot() == DaySlot.SESSION && moment.exact();
            LocalDate day = sameDay ? moment.day() : moment.day().minusDays(1);
            while (!VenueCalendars.newYork().tradingDay(day)) day = day.minusDays(1);
            return ZonedDateTime.of(day, GermanMoment.open(day), GermanMoment.ZONE);
        }
    },
    MORNING("Am Morgen des Tages") {
        @Override ZonedDateTime moment(CalendarItem item) {
            return ZonedDateTime.of(item.day(), LocalTime.of(8, 0), GermanMoment.ZONE);
        }
    },
    HOUR_BEFORE("Eine Stunde vorher") {
        @Override ZonedDateTime moment(CalendarItem item) {
            LocalTime start = item.moment().exact() ? item.moment().time() : item.moment().from();
            return start == null ? null : ZonedDateTime.of(item.day(), start, GermanMoment.ZONE).minusHours(1);
        }
    };

    private final String label;

    ReminderTime(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Null when the date gives no hour to count from. */
    abstract ZonedDateTime moment(CalendarItem item);

    /** The moment itself; empty when the date has no hour to count from. */
    public Optional<Instant> at(CalendarItem item) {
        return Optional.ofNullable(moment(item)).map(ZonedDateTime::toInstant);
    }

    /** "Dienstag, 29. Dezember, 15:30 Uhr"; empty when the date has no hour to count from. */
    public String when(CalendarItem item, LocalDate today) {
        ZonedDateTime moment = moment(item);
        if (moment == null) return "";
        LocalDate day = moment.toLocalDate();
        String name = day.equals(today) ? "heute" : day.equals(today.plusDays(1)) ? "morgen" : EventPhrases.weekday(day) + ", " + BriefingText.day(day, today);
        return name + ", " + GermanMoment.clock(moment.toLocalTime()) + " Uhr";
    }

    /** What the reminder says when it goes off, e.g. "NVIDIA: Quartalszahlen heute nach Börsenschluss (ab 22:00 Uhr)". */
    public String title(CalendarItem item) {
        ZonedDateTime moment = moment(item);
        LocalDate then = moment == null ? item.day() : moment.toLocalDate();
        String what = item.group().security() ? item.title() + ": " + item.group().label() : item.title();
        return what + " " + EventPhrases.on(item.moment(), then);
    }
}
