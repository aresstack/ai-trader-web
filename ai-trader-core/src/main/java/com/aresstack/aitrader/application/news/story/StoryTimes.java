package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** When something was, in the words a person uses who looks at it now: "08:02", "Di 17:30", "Neu seit gestern, 22:14". */
public final class StoryTimes {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY);

    private StoryTimes() {
    }

    /** As short as it is clear: the time of day for today, with the weekday for the last days, the date before that. */
    public static String brief(Instant time, NewsTimePrecision precision, Instant now, ZoneId zone) {
        ZonedDateTime then = time.atZone(zone);
        long days = days(time, now, zone);
        if (days >= 7) return SHORT.format(then);
        // A day stays a day: a time nobody stated is not made up.
        if (precision == NewsTimePrecision.DAY) return days <= 0 ? "Heute" : weekday(then);
        return days <= 0 ? CLOCK.format(then) : weekday(then) + " " + CLOCK.format(then);
    }

    private static String weekday(ZonedDateTime day) {
        return day.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.GERMANY).replace(".", "");
    }

    /** The time of day alone, where the day is told by a caption; empty when only the day is known. */
    public static String clock(Instant time, NewsTimePrecision precision, ZoneId zone) {
        return precision == NewsTimePrecision.DAY ? "" : CLOCK.format(time.atZone(zone));
    }

    /** "Heute, 08:02", "Gestern, 17:30", "Montag, 28. Dezember, 17:30". */
    public static String full(Instant time, NewsTimePrecision precision, Instant now, ZoneId zone) {
        String day = day(time.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate());
        return precision == NewsTimePrecision.DAY ? day : day + ", " + CLOCK.format(time.atZone(zone));
    }

    /** "Heute", "Gestern", "Montag, 28. Dezember". */
    public static String day(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(day, today);
        return days == 0 ? "Heute" : days == 1 ? "Gestern" : DAY.format(day);
    }

    /** The words of {@link #full} and {@link #day} inside a sentence: "heute, 08:02", "gestern", "Montag, 28. Dezember". */
    public static String within(String told) {
        return told.startsWith("Heute") || told.startsWith("Gestern") ? told.substring(0, 1).toLowerCase(Locale.GERMANY) + told.substring(1) : told;
    }

    /** "Neu seit 22:14", "Neu seit gestern, 22:14", "Neu seit Montag, 28. Dezember". */
    public static String since(Instant time, Instant now, ZoneId zone) {
        long days = days(time, now, zone);
        ZonedDateTime then = time.atZone(zone);
        return "Neu seit " + (days <= 0 ? CLOCK.format(then) : days == 1 ? "gestern, " + CLOCK.format(then) : DAY.format(then));
    }

    private static long days(Instant time, Instant now, ZoneId zone) {
        return ChronoUnit.DAYS.between(time.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate());
    }
}
