package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.events.EventDetails;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Economic figures as a German reader writes them: "2,7 %", "227 Tsd.", "8,14 Mio.", "−98,2 Mrd. $". */
public final class EconomicFigures {
    private static final Pattern MONTH = Pattern.compile("(?i)\\A(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?\\s+(\\d{4})\\z");
    private static final Pattern QUARTER = Pattern.compile("(?i)\\Aq([1-4])\\s*/?\\s*(\\d{4})\\z");
    /** Weekly figures: the source writes the last day of the week, and around new year the wrong year. */
    private static final Pattern WEEK = Pattern.compile("\\A(\\d{1,2})/(\\d{1,2})(?:\\s+\\d{4})?\\z");
    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec");
    private static final List<String> GERMAN_MONTHS = List.of("Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September",
            "Oktober", "November", "Dezember");

    /** A thousand, a million and so on, each a thousand times the one before. */
    private static final String SCALES = "KMBT";
    private static final Pattern SCALED = Pattern.compile("(?i)(\\$ )?([" + SCALES + "])");

    private EconomicFigures() {
    }

    /** The value with its unit; empty without a value. */
    public static String value(EventDetails.Reading reading) {
        if (reading == null) return "";
        String unit = unit(reading.unit());
        int decimals = Math.max(0, Math.min(3, reading.value().stripTrailingZeros().scale()));
        // A percentage keeps its place after the comma, so "3,0 %" and "2,9 %" read as the same kind of figure.
        String number = unit.equals("%") && decimals == 0 && reading.value().scale() > 0 ? oneDecimal(reading.value()) : BriefingText.number(reading.value(), decimals);
        return unit.isEmpty() ? number : number + " " + unit;
    }

    /**
     * The same figures one unit smaller when every one of them is below one: "562 Tsd., erwartet 652 Tsd." instead of
     * "0,562 Mio., erwartet 0,652 Mio.". Otherwise unchanged, so that what stands side by side keeps one unit.
     */
    static EventDetails.Economic readable(EventDetails.Economic row) {
        List<EventDetails.Reading> readings = Stream.of(row.previous(), row.consensus(), row.actual()).filter(Objects::nonNull).toList();
        if (readings.stream().allMatch(reading -> reading.value().signum() == 0)) return row;
        Matcher unit = SCALED.matcher(readings.get(0).unit());
        if (!unit.matches()) return row;
        for (EventDetails.Reading reading : readings) {
            if (!reading.unit().equalsIgnoreCase(unit.group()) || reading.value().abs().compareTo(BigDecimal.ONE) >= 0) return row;
        }
        int scale = SCALES.indexOf(unit.group(2).toUpperCase(Locale.ROOT));
        String smaller = ((unit.group(1) == null ? "" : "$ ") + (scale == 0 ? "" : SCALES.charAt(scale - 1))).strip();
        return new EventDetails.Economic(row.title(), smaller(row.previous(), smaller), smaller(row.consensus(), smaller), smaller(row.actual(), smaller));
    }

    private static EventDetails.Reading smaller(EventDetails.Reading reading, String unit) {
        return reading == null ? null : new EventDetails.Reading(reading.value().movePointRight(3), unit, reading.period());
    }

    private static String oneDecimal(BigDecimal value) {
        String text = BriefingText.number(value, 1);
        return text.contains(",") ? text : text + ",0";
    }

    static String unit(String unit) {
        String text = unit == null ? "" : unit.strip();
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "k" -> "Tsd.";
            case "m" -> "Mio.";
            case "b" -> "Mrd.";
            case "t" -> "Bio.";
            case "$ k" -> "Tsd. $";
            case "$ m", "$ million" -> "Mio. $";
            case "$ b", "$ billion" -> "Mrd. $";
            case "$ t", "$ trillion" -> "Bio. $";
            case "bcf" -> "Mrd. Kubikfuß";
            default -> text;
        };
    }

    /** The reporting period in German, e.g. "November", "3. Quartal", "Woche bis 19. Dezember"; the year only when it is another one. */
    public static String period(String period, LocalDate release) {
        String text = period == null ? "" : period.strip();
        Matcher month = MONTH.matcher(text);
        if (month.matches()) {
            String name = GERMAN_MONTHS.get(MONTHS.indexOf(month.group(1).toLowerCase(Locale.ROOT)));
            return withYear(name, Integer.parseInt(month.group(2)), release);
        }
        Matcher quarter = QUARTER.matcher(text);
        if (quarter.matches()) return withYear(quarter.group(1) + ". Quartal", Integer.parseInt(quarter.group(2)), release);
        Matcher week = WEEK.matcher(text);
        if (week.matches()) {
            int number = Integer.parseInt(week.group(1));
            if (number >= 1 && number <= 12) return "Woche bis " + Integer.parseInt(week.group(2)) + ". " + GERMAN_MONTHS.get(number - 1);
        }
        return text;
    }

    private static String withYear(String name, int year, LocalDate release) {
        // A figure for December that comes in January needs no year; one for a quarter long gone does.
        boolean clear = release == null || Math.abs(release.getYear() * 12 + release.getMonthValue() - year * 12 - 6) <= 12;
        return clear ? name : name + " " + year;
    }
}
