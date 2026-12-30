package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The head of the page: the day, what the exchanges are doing, and the state of the markets in one sentence.
 *
 * @param date     "Mittwoch, 30. Dezember"
 * @param sessions one or two statements about the exchanges
 * @param market   the markets in one sentence, from their figures; empty while none is known
 */
public record TodayHeader(String date, List<Statement> sessions, String market) {
    /**
     * @param text   e.g. "New York öffnet in 2 Stunden."
     * @param detail the exact times behind it, for the tooltip
     */
    public record Statement(String text, String detail) {
    }

    /** Further away than this an opening is told by its time of day. */
    private static final Duration COUNTED = Duration.ofHours(7);

    public TodayHeader {
        sessions = List.copyOf(sessions);
        market = market == null ? "" : market;
    }

    public static TodayHeader of(TodayMoment moment, String market) {
        return new TodayHeader(TodayText.day(moment.today()), statements(moment), market);
    }

    /**
     * One exchange with the words for it.
     *
     * @param country where a day without trading is a public holiday; empty when it need not be one
     */
    private record Venue(String name, String country, TradingCalendar calendar) {
        Instant opens(LocalDate day) {
            return day.atTime(calendar.sessionOpen(day)).atZone(calendar.zone()).toInstant();
        }

        Instant closes(LocalDate day) {
            return calendar.sessionEnd(day);
        }

        LocalDate next(LocalDate after) {
            LocalDate day = after.plusDays(1);
            while (!calendar.tradingDay(day)) day = day.plusDays(1);
            return day;
        }

        /** "9:00 bis 17:30 Uhr", with a word when the day ends early. */
        String hours(LocalDate day) {
            return "Handel von " + TodayText.time(opens(day)) + " bis " + TodayText.time(closes(day)) + " Uhr"
                    + (calendar.shortDay(day) ? ", heute verkürzt" : "") + ".";
        }
    }

    private static List<Statement> statements(TodayMoment moment) {
        Venue xetra = new Venue("Xetra", "", TodayMoment.xetra());
        Venue newYork = new Venue("New York", "den USA", TodayMoment.newYork());
        LocalDate today = moment.today();
        if (moment.weekend()) return resting(xetra, newYork, today);
        Statement here = today(xetra, moment);
        Statement there = today(newYork, moment);
        if (moment.phase() != DayPhase.EVENING) return List.of(here, there);
        // Xetra is over: New York comes first, and once it has closed as well the next opening is what counts.
        boolean over = !newYork.calendar().tradingDay(today) || !moment.now().isBefore(newYork.closes(today));
        return over ? List.of(there, opening(xetra, xetra.next(today), today)) : List.of(there);
    }

    private static Statement today(Venue venue, TodayMoment moment) {
        LocalDate today = moment.today();
        TradingCalendar calendar = venue.calendar();
        if (!calendar.tradingDay(today)) {
            String name = calendar.holiday(today).orElse("");
            LocalDate next = venue.next(today);
            // Xetra also rests on days that are no public holiday, such as Christmas Eve; New York only on holidays.
            return new Statement((venue.country().isEmpty() ? venue.name() + " bleibt heute geschlossen" : "Heute Feiertag in " + venue.country())
                    + (name.isEmpty() ? "" : " (" + name + ")") + ".", venue.name() + " öffnet wieder " + TodayText.ahead(next, today) + " um " + TodayText.time(venue.opens(next)) + " Uhr.");
        }
        Instant opens = venue.opens(today);
        Instant closes = venue.closes(today);
        String hours = venue.name() + ": " + venue.hours(today);
        if (moment.now().isBefore(opens)) {
            Duration left = Duration.between(moment.now(), opens);
            return new Statement(venue.name() + " öffnet " + (left.compareTo(COUNTED) > 0 ? "um " + TodayText.time(opens) + " Uhr" : countdown(left))
                    + (calendar.shortDay(today) ? ", heute nur bis " + TodayText.time(closes) + " Uhr" : "") + ".", hours);
        }
        if (moment.now().isBefore(closes)) {
            return new Statement(calendar.shortDay(today) ? venue.name() + " ist heute nur bis " + TodayText.time(closes) + " Uhr geöffnet."
                    : venue.name() + " ist geöffnet bis " + TodayText.time(closes) + " Uhr.", hours);
        }
        return new Statement(venue.name() + " hat geschlossen.", hours);
    }

    /** At a weekend or on a holiday of both: when trading goes on. */
    private static List<Statement> resting(Venue xetra, Venue newYork, LocalDate today) {
        List<Statement> result = new ArrayList<>();
        String here = xetra.calendar().holiday(today).orElse("");
        String there = newYork.calendar().holiday(today).orElse("");
        if (!here.isEmpty() || !there.isEmpty()) {
            String name = here.isEmpty() ? there : here;
            result.add(new Statement("Xetra und New York bleiben heute geschlossen (" + name + ").", ""));
        }
        LocalDate nextHere = xetra.next(today);
        LocalDate nextThere = newYork.next(today);
        if (nextHere.equals(nextThere)) {
            result.add(new Statement("Die Börsen öffnen wieder " + TodayText.ahead(nextHere, today) + ".",
                    "Xetra um " + TodayText.time(xetra.opens(nextHere)) + " Uhr, New York um " + TodayText.time(newYork.opens(nextHere)) + " Uhr."));
        } else {
            result.add(opening(xetra, nextHere, today));
            result.add(opening(newYork, nextThere, today));
        }
        return result;
    }

    private static Statement opening(Venue venue, LocalDate day, LocalDate today) {
        return new Statement(venue.name() + " öffnet " + TodayText.ahead(day, today) + " um " + TodayText.time(venue.opens(day)) + " Uhr.",
                venue.name() + ": Handel von " + TodayText.time(venue.opens(day)) + " bis " + TodayText.time(venue.closes(day)) + " Uhr.");
    }

    /** "in 35 Minuten", "in knapp 2 Stunden", "in gut 3½ Stunden". */
    static String countdown(Duration left) {
        long minutes = (left.toSeconds() + 59) / 60;
        if (minutes <= 1) return "in einer Minute";
        if (minutes < 55) return "in " + minutes + " Minuten";
        long halves = Math.round(minutes / 30.0);
        long off = minutes - halves * 30;
        String about = off > 5 ? "gut " : off < -5 ? "knapp " : "";
        long whole = halves / 2;
        boolean half = halves % 2 == 1;
        return "in " + about + (whole == 1 && !half ? "einer Stunde" : whole + (half ? "½" : "") + " Stunden");
    }
}
