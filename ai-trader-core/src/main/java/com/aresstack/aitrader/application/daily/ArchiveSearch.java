package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What somebody types to find a report again: words, and with them a day, a span of days or which report it was, the way
 * people say it: "Zölle letzte Woche", "29.12.", "Abendbericht vom Freitag".
 *
 * @param words what has to stand in the report; empty for any
 * @param from  first day; null for no bound
 * @param to    last day; null for no bound
 * @param kind  null for every kind
 */
public record ArchiveSearch(String words, LocalDate from, LocalDate to, DailyKind kind) {
    private static final List<String> MONTHS = List.of("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember");
    private static final List<String> DAYS = List.of("montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag");
    private static final String LAST = "(?:letzte|vorige|vergangene)[nr]?";
    private static final Pattern WEEK = part("(" + LAST + "|diese[nr]?) woche");
    private static final Pattern MONTH = part("(" + LAST + "|diese[nm]?) monats?");
    private static final Pattern NEAR = part("(heute|gestern|vorgestern)");
    private static final Pattern WEEKDAY = part("(?:" + LAST + " )?(" + String.join("|", DAYS) + ")");
    private static final Pattern DATE = part("(\\d{1,2})\\. ?(\\d{1,2})(?:\\.(?: ?(\\d{4}|\\d{2}))?)?");
    private static final Pattern ISO = part("(\\d{4})-(\\d{2})-(\\d{2})");
    private static final Pattern NAMED = part("(\\d{1,2})\\.? (" + String.join("|", MONTHS) + ")(?: (\\d{4}))?");
    private static final Pattern WHOLE_MONTH = part("(" + String.join("|", MONTHS) + ")(?: (\\d{4}))?");

    /** A saying of its own between other words, with the small word people put before it; "seit" leaves the end open. */
    private static Pattern part(String saying) {
        return Pattern.compile("(?<![\\p{L}\\p{N}.])(?:(seit|ab|am|vom|von|im|in|der|den|für) )*" + saying + "(?![\\p{L}\\p{N}])");
    }

    private record Days(LocalDate from, LocalDate to) {
    }

    @FunctionalInterface
    private interface Meaning {
        /** The days a match means; null when there is no such day. The first group is the small word before it. */
        Days of(Matcher match);
    }

    public static ArchiveSearch of(String typed, LocalDate today) {
        String text = (typed == null ? "" : typed).replace('\u00A0', ' ').strip().replaceAll("\\s+", " ");
        DailyKind kind = null;
        for (DailyKind each : DailyKind.values()) {
            int at = lower(text).indexOf(lower(each.title()));
            if (at < 0) continue;
            kind = each;
            text = cut(text, at, at + each.title().length());
            break;
        }
        String[] rest = {text};
        Days days = said(rest, ISO, match -> day(number(match, 2), number(match, 3), number(match, 4), today));
        if (days == null) days = said(rest, WEEK, match -> {
            LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(match.group(2).startsWith("dies") ? 0 : 1);
            return new Days(monday, monday.plusDays(6));
        });
        if (days == null) days = said(rest, MONTH, match -> month(YearMonth.from(today).minusMonths(match.group(2).startsWith("dies") ? 0 : 1)));
        if (days == null) days = said(rest, NEAR, match -> only(today.minusDays(List.of("heute", "gestern", "vorgestern").indexOf(match.group(2)))));
        if (days == null) days = said(rest, WEEKDAY, match -> only(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.of(DAYS.indexOf(match.group(2)) + 1)))));
        if (days == null) days = said(rest, NAMED, match -> day(match.group(4) == null ? null : number(match, 4), MONTHS.indexOf(match.group(3)) + 1, number(match, 2), today));
        if (days == null) days = said(rest, DATE, match -> day(match.group(4) == null ? null : number(match, 4), number(match, 3), number(match, 2), today));
        if (days == null) days = said(rest, WHOLE_MONTH, match -> {
            YearMonth month = YearMonth.of(match.group(3) == null ? today.getYear() : number(match, 3), MONTHS.indexOf(match.group(2)) + 1);
            return month(match.group(3) == null && month.atDay(1).isAfter(today) ? month.minusYears(1) : month);
        });
        return new ArchiveSearch(rest[0], days == null ? null : days.from(), days == null ? null : days.to(), kind);
    }

    /** Looks for the saying, takes it out of the text and gives its days. */
    private static Days said(String[] text, Pattern saying, Meaning meaning) {
        Matcher match = saying.matcher(lower(text[0]));
        while (match.find()) {
            Days days = meaning.of(match);
            if (days == null) continue;
            text[0] = cut(text[0], match.start(), match.end());
            return "seit".equals(match.group(1)) || "ab".equals(match.group(1)) ? new Days(days.from(), null) : days;
        }
        return null;
    }

    /** A day by its numbers; without a year the last one there was. */
    private static Days day(Integer year, int month, int day, LocalDate today) {
        try {
            if (year != null) return only(LocalDate.of(year < 100 ? 2000 + year : year, month, day));
            LocalDate found = LocalDate.of(today.getYear(), month, day);
            return only(found.isAfter(today) ? LocalDate.of(today.getYear() - 1, month, day) : found);
        } catch (DateTimeException none) {
            return null;
        }
    }

    private static Days only(LocalDate day) {
        return new Days(day, day);
    }

    private static Days month(YearMonth month) {
        return new Days(month.atDay(1), month.atEndOfMonth());
    }

    private static int number(Matcher match, int group) {
        return Integer.parseInt(match.group(group));
    }

    private static String cut(String text, int from, int to) {
        return (text.substring(0, from) + " " + text.substring(to)).strip().replaceAll("\\s+", " ");
    }

    private static String lower(String text) {
        return text.toLowerCase(Locale.GERMAN);
    }

    /** Nothing was typed that narrows the archive. */
    public boolean everything() {
        return words.isEmpty() && from == null && to == null && kind == null;
    }

    public DailyReportStore.Query query(int most) {
        return new DailyReportStore.Query(words, from, to, kind, most);
    }
}
