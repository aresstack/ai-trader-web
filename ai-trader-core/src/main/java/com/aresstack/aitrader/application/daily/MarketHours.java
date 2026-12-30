package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * On which days Frankfurt and New York trade otherwise than usual: holidays, early closes, and the weeks in which
 * only one side of the Atlantic has changed its clocks.
 */
final class MarketHours {
    /** The opening in New York by German clocks for most of the year. */
    static final LocalTime USUAL_OPENING = LocalTime.of(15, 30);
    private static final TradingCalendar FRANKFURT = VenueCalendars.of("ETR");
    private static final TradingCalendar NEW_YORK = VenueCalendars.newYork();

    /** Something about a day the reader has to know, as a whole sentence. */
    record Note(LocalDate day, String subject, List<String> names, String statement) {
    }

    private MarketHours() {
    }

    static boolean germanyTrades(LocalDate day) {
        return FRANKFURT.tradingDay(day);
    }

    static boolean trades(LocalDate day) {
        return FRANKFURT.tradingDay(day) || NEW_YORK.tradingDay(day);
    }

    /** The first day after {@code day} on which Frankfurt or New York trades. */
    static LocalDate next(LocalDate day) {
        LocalDate next = day.plusDays(1);
        while (!trades(next)) next = next.plusDays(1);
        return next;
    }

    /** When the exchange of a country opens: New York for "US", Frankfurt for any other. */
    static LocalTime opening(String country, LocalDate day, ZoneId zone) {
        TradingCalendar exchange = country.equals("US") ? NEW_YORK : FRANKFURT;
        return day.atTime(exchange.sessionOpen(day)).atZone(exchange.zone()).withZoneSameInstant(zone).toLocalTime();
    }

    static LocalTime opening(LocalDate day, ZoneId zone) {
        return opening("US", day, zone);
    }

    /** When New York closes, and with it the day of every security: German shares are traded up to then, too. */
    static LocalTime closing(LocalDate day, ZoneId zone) {
        return day.atTime(NEW_YORK.sessionClose(day)).atZone(NEW_YORK.zone()).withZoneSameInstant(zone).toLocalTime();
    }

    /** What is unusual between the two days, both included, the earliest first. */
    static List<Note> notes(LocalDate first, LocalDate last, LocalDate today, ZoneId zone) {
        List<Note> notes = new ArrayList<>();
        boolean shifted = false;
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            LocalDate each = day;
            String when = DailyText.coming(day, today);
            Optional<String> german = weekday(day) ? FRANKFURT.holiday(day) : Optional.empty();
            Optional<String> american = weekday(day) ? NEW_YORK.holiday(day) : Optional.empty();
            if (german.isPresent() && german.equals(american)) {
                notes.add(new Note(each, "Börsen", List.of("Frankfurt", "New York", "Wall Street"),
                        DailyText.upper(when) + " bleiben die Börsen in Frankfurt und New York geschlossen: " + german.get() + "."));
                continue;
            }
            german.ifPresent(name -> notes.add(new Note(each, "Börse Frankfurt", List.of("Frankfurt", "Xetra"),
                    DailyText.upper(when) + " bleibt die Börse in Frankfurt geschlossen: " + name + ".")));
            if (FRANKFURT.shortDay(day)) {
                notes.add(new Note(day, "Börse Frankfurt", List.of("Frankfurt", "Xetra"), DailyText.upper(when) + " schließt die Börse in Frankfurt schon um "
                        + DailyText.time(FRANKFURT.sessionClose(day)) + "."));
            }
            american.ifPresent(name -> notes.add(new Note(each, "Wall Street", List.of("New York"),
                    DailyText.upper(when) + " bleibt die Wall Street geschlossen: " + name + ".")));
            if (!NEW_YORK.tradingDay(day)) continue;
            LocalTime opening = opening(day, zone);
            boolean moved = zone.equals(VenueCalendars.BERLIN) && !opening.equals(USUAL_OPENING);
            if (moved && !shifted) {
                shifted = true;
                notes.add(new Note(day, "Wall Street", List.of("New York"), "Wegen der Zeitumstellung öffnet die Wall Street " + when + " schon um "
                        + DailyText.time(opening) + "."));
            }
            if (NEW_YORK.shortDay(day)) {
                notes.add(new Note(day, "Wall Street", List.of("New York"), DailyText.upper(when) + " schließt die Wall Street schon um " + DailyText.time(closing(day, zone)) + "."));
            }
        }
        return notes;
    }

    private static boolean weekday(LocalDate day) {
        return day.getDayOfWeek().getValue() <= 5;
    }
}
