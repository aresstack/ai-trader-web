package com.aresstack.aitrader.application.briefing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Pattern;

/** Numbers and days the way they are said, not the way they are stored. */
public final class BriefingText {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMAN);
    private static final DateTimeFormatter DAY_AND_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("dd.MM.yy", Locale.GERMAN);
    /** The blanks at which a line must not end. */
    private static final Pattern BEFORE_UNIT = Pattern.compile("(?<=\\d) (?=(?:Tsd|Mio|Mrd|Bio)\\.|[$€£¥%]|[A-Z]{3}\\b|Tagen?\\b|Jahr)|(?<=(?:Tsd|Mio|Mrd|Bio)\\.) (?=[$€£¥]|[A-Z]{3}\\b)");

    private BriefingText() {
    }

    /** A plain number with at most the given decimals, e.g. "14,2". */
    public static String number(BigDecimal value, int decimals) {
        if (value == null) return "";
        DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        format.setMaximumFractionDigits(decimals);
        format.setRoundingMode(RoundingMode.HALF_UP);
        String text = format.format(value);
        return text.equals("-0") ? "0" : minus(text);
    }

    public static String number(double value, int decimals) {
        return number(BigDecimal.valueOf(value), decimals);
    }

    /** A sentence for a label with several lines: none of them ends between a number and its unit, e.g. in "4,8 Mio. $". */
    public static String unbroken(String text) {
        return BEFORE_UNIT.matcher(text).replaceAll("\u00a0");
    }

    /** A move with its sign, e.g. "+1,8 %" or "−4,2 %". */
    public static String signed(double percent) {
        String text = number(Math.abs(percent), Math.abs(percent) >= 20 ? 0 : 1);
        return (text.equals("0") ? "" : percent < 0 ? "−" : "+") + text + " %";
    }

    /** A percentage without a sign, e.g. "4,2 %". */
    public static String percent(double percent) {
        return number(percent, Math.abs(percent) >= 20 ? 0 : 1) + " %";
    }

    /** A price with its currency, two decimals or more for cheap securities, e.g. "128,40 $". */
    public static String price(BigDecimal value, String currency) {
        if (value == null) return "";
        int decimals = value.abs().compareTo(BigDecimal.ONE) < 0 ? 3 : 2;
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        format.setMaximumFractionDigits(decimals);
        format.setRoundingMode(RoundingMode.HALF_UP);
        return (minus(format.format(value)) + " " + sign(currency)).strip();
    }

    /** A sum of money in the largest fitting unit, e.g. "12,4 Mrd. $". */
    public static String money(BigDecimal value, String currency) {
        if (value == null) return "";
        BigDecimal size = value.abs();
        String unit;
        BigDecimal shown;
        if (size.compareTo(BigDecimal.valueOf(1_000_000_000_000L)) >= 0) {
            shown = value.movePointLeft(12);
            unit = " Bio.";
        } else if (size.compareTo(BigDecimal.valueOf(1_000_000_000L)) >= 0) {
            shown = value.movePointLeft(9);
            unit = " Mrd.";
        } else if (size.compareTo(BigDecimal.valueOf(1_000_000L)) >= 0) {
            shown = value.movePointLeft(6);
            unit = " Mio.";
        } else {
            shown = value;
            unit = "";
        }
        int decimals = unit.isEmpty() ? 2 : shown.abs().compareTo(BigDecimal.valueOf(100)) >= 0 ? 0 : 1;
        return (number(shown, decimals) + unit + " " + sign(currency)).strip();
    }

    /** "$" and "€" are read faster than their codes, an index counts points; every other currency keeps its code. */
    public static String sign(String currency) {
        if (currency == null) return "";
        return switch (currency.strip().toUpperCase(Locale.ROOT)) {
            case "USD" -> "$";
            case "EUR" -> "€";
            case "PKT", "PKT.", "PTS", "XXP" -> "Punkte";
            default -> currency.strip();
        };
    }

    /** A day in words, with the year only when it is another one, e.g. "28. Januar". */
    public static String day(LocalDate day, LocalDate today) {
        if (day == null) return "";
        boolean near = today != null && (day.getYear() == today.getYear() || Math.abs(ChronoUnit.DAYS.between(today, day)) < 180);
        return (near ? DAY : DAY_AND_YEAR).format(day);
    }

    /** A day in digits for narrow places, e.g. "28.01.27". */
    public static String shortDay(LocalDate day) {
        return day == null ? "" : SHORT.format(day);
    }

    /** How far away a day is, e.g. "heute", "morgen", "in 12 Tagen" or "in 3 Monaten". */
    public static String until(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        if (days == 0) return "heute";
        if (days == 1) return "morgen";
        if (days == 2) return "übermorgen";
        if (days == -1) return "gestern";
        if (days < 0) return days > -45 ? "vor " + -days + " Tagen" : "vor " + Math.round(-days / 30.4) + " Monaten";
        if (days <= 45) return "in " + days + " Tagen";
        return "in " + Math.round(days / 30.4) + " Monaten";
    }

    /** When a session was: "heute", "gestern", the weekday within the last week, else the day. */
    public static String session(LocalDate session, LocalDate today) {
        long days = ChronoUnit.DAYS.between(session, today);
        if (days <= 0) return "heute";
        if (days == 1) return "gestern";
        if (days < 7) return "am " + weekday(session.getDayOfWeek());
        return "am " + day(session, today);
    }

    private static String weekday(DayOfWeek day) {
        return day.getDisplayName(java.time.format.TextStyle.FULL, Locale.GERMAN);
    }

    private static String minus(String text) {
        return text.startsWith("-") ? "−" + text.substring(1) : text;
    }
}
