package com.aresstack.aitrader.adapter.finviz.screener;

import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.EarningsDate.Phase;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the earnings cell of a Finviz table. The screener page writes {@code Dec 22/b} (before
 * the market opens) or {@code Dec 22/a} (after it closes) without a year; it shows the report
 * closest to today, which may already be over. The year is only filled in when one candidate is
 * clearly the closest; otherwise the text stays as it is.
 */
final class FinvizEarnings {
    /** A quarterly report is at most about a quarter away; beyond this the year is a guess. */
    static final long CLEAR_DISTANCE_DAYS = 120;
    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec");
    private static final Pattern SHORT = Pattern.compile("([A-Za-z]{3})[a-z]*\\.?\\s+(\\d{1,2})(?:,?\\s+(\\d{4}))?(?:\\s*/\\s*([abAB])|\\s+(BMO|AMC|bmo|amc))?");
    private static final Pattern US_DATE = Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})(?:\\s+(\\d{1,2}):(\\d{2})(?::\\d{2})?\\s*([AaPp][Mm])?)?");
    private static final Pattern ISO = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2}).*");
    private static final LocalTime OPEN = LocalTime.of(9, 30);
    private static final LocalTime CLOSE = LocalTime.of(16, 0);

    private FinvizEarnings() {
    }

    /** @param today the current day of the US market, used to find the year of a date without one */
    static EarningsDate parse(String cell, LocalDate today) {
        String raw = cell == null ? "" : cell.strip();
        if (raw.isEmpty() || raw.equals("-") || raw.equals("–")) return new EarningsDate(raw, null, Phase.UNKNOWN, false);
        try {
            Matcher shortForm = SHORT.matcher(raw);
            if (shortForm.matches()) {
                int month = MONTHS.indexOf(shortForm.group(1).toLowerCase(Locale.ROOT)) + 1;
                if (month == 0) return new EarningsDate(raw, null, Phase.UNKNOWN, false);
                int day = Integer.parseInt(shortForm.group(2));
                Phase phase = phase(shortForm.group(4) != null ? shortForm.group(4) : shortForm.group(5));
                if (shortForm.group(3) != null) return new EarningsDate(raw, LocalDate.of(Integer.parseInt(shortForm.group(3)), month, day), phase, false);
                LocalDate date = closest(month, day, today);
                return new EarningsDate(raw, date, phase, date == null);
            }
            Matcher us = US_DATE.matcher(raw);
            if (us.matches()) {
                LocalDate date = LocalDate.of(Integer.parseInt(us.group(3)), Integer.parseInt(us.group(1)), Integer.parseInt(us.group(2)));
                return new EarningsDate(raw, date, us.group(4) == null ? Phase.UNKNOWN : phase(us), false);
            }
            Matcher iso = ISO.matcher(raw);
            if (iso.matches()) {
                return new EarningsDate(raw, LocalDate.of(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)),
                        Integer.parseInt(iso.group(3))), Phase.UNKNOWN, false);
            }
        } catch (DateTimeException | NumberFormatException invalid) {
            // Not a date after all; the text is kept.
        }
        return new EarningsDate(raw, null, Phase.UNKNOWN, false);
    }

    private static Phase phase(String mark) {
        if (mark == null) return Phase.UNKNOWN;
        return switch (mark.toLowerCase(Locale.ROOT)) {
            case "b", "bmo" -> Phase.BEFORE_OPEN;
            case "a", "amc" -> Phase.AFTER_CLOSE;
            default -> Phase.UNKNOWN;
        };
    }

    /** The export states a time of day; only its side of the trading session is used. */
    private static Phase phase(Matcher us) {
        int hour = Integer.parseInt(us.group(4));
        String half = us.group(6);
        if (half != null) {
            hour = hour % 12 + (half.equalsIgnoreCase("pm") ? 12 : 0);
        }
        LocalTime time = LocalTime.of(hour, Integer.parseInt(us.group(5)));
        if (time.equals(LocalTime.MIDNIGHT)) return Phase.UNKNOWN;
        if (time.isBefore(OPEN)) return Phase.BEFORE_OPEN;
        return time.isBefore(CLOSE) ? Phase.UNKNOWN : Phase.AFTER_CLOSE;
    }

    /** The date in the year that brings it closest to today; null when no year is clearly closest. */
    private static LocalDate closest(int month, int day, LocalDate today) {
        LocalDate best = null;
        long bestDistance = Long.MAX_VALUE;
        for (int year = today.getYear() - 1; year <= today.getYear() + 1; year++) {
            LocalDate candidate;
            try {
                candidate = LocalDate.of(year, month, day);
            } catch (DateTimeException noSuchDay) {
                continue;
            }
            long distance = Math.abs(ChronoUnit.DAYS.between(today, candidate));
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return bestDistance <= CLEAR_DISTANCE_DAYS ? best : null;
    }
}
