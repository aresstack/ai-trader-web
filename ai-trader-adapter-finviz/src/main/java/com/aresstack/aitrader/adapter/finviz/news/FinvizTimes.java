package com.aresstack.aitrader.adapter.finviz.news;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Date and time notations of Finviz tables, all in New York time: {@code Dec-21-26 09:15AM},
 * {@code Today 09:15AM}, {@code 09:15AM} (same day as the row above), {@code Dec-21},
 * {@code Dec 18 '26}, {@code Dec 21 04:31 PM}. A day without year is the latest such day that is
 * not in the future.
 */
public final class FinvizTimes {
    public static final ZoneId ZONE = ZoneId.of("America/New_York");
    private static final Pattern DAY = Pattern.compile("\\b([A-Z][a-z]{2})[- ](\\d{1,2})(?:(?:-|,? ?')(\\d{2,4}))?\\b");
    private static final Pattern TIME = Pattern.compile("\\b(\\d{1,2}):(\\d{2}) ?([AaPp][Mm])\\b");
    private static final Pattern TODAY = Pattern.compile("\\bToday\\b", Pattern.CASE_INSENSITIVE);

    /**
     * @param day  null when the text names none
     * @param time null when the text names none
     */
    public record Stamp(LocalDate day, LocalTime time) {
        public Instant instant() {
            return day == null || time == null ? null : day.atTime(time).atZone(ZONE).toInstant();
        }
    }

    private FinvizTimes() {
    }

    /**
     * @param carriedDay day of the row above, used when the text only names a time; null when there is none
     */
    public static Stamp read(String text, LocalDate carriedDay, Instant now) {
        LocalDate today = now.atZone(ZONE).toLocalDate();
        String value = text == null ? "" : text;
        LocalTime time = null;
        Matcher clock = TIME.matcher(value);
        if (clock.find()) {
            int hour = Integer.parseInt(clock.group(1)) % 12;
            if (clock.group(3).equalsIgnoreCase("PM")) hour += 12;
            int minute = Integer.parseInt(clock.group(2));
            if (minute < 60) time = LocalTime.of(hour, minute);
        }
        LocalDate day = null;
        if (TODAY.matcher(value).find()) {
            day = today;
        } else {
            Matcher date = DAY.matcher(value);
            while (date.find() && day == null) day = day(date.group(1), date.group(2), date.group(3), today);
        }
        if (day == null && time != null) day = carriedDay;
        return new Stamp(day, time);
    }

    private static LocalDate day(String monthName, String dayOfMonth, String year, LocalDate today) {
        Month month = null;
        for (Month candidate : Month.values()) {
            if (candidate.name().substring(0, 3).equalsIgnoreCase(monthName)) month = candidate;
        }
        if (month == null) return null;
        int dayNumber = Integer.parseInt(dayOfMonth);
        try {
            if (year != null) {
                int value = Integer.parseInt(year);
                return LocalDate.of(value < 100 ? 2000 + value : value, month, dayNumber);
            }
            LocalDate candidate = LocalDate.of(today.getYear(), month, dayNumber);
            return candidate.isAfter(today.plusDays(1)) ? candidate.minusYears(1) : candidate;
        } catch (java.time.DateTimeException impossible) {
            return null;
        }
    }

}
