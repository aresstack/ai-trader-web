package com.aresstack.aitrader.application.today;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Pattern;

/** Figures, days and times as the page "Heute" and the advisors who read it write them. */
public final class TodayText {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("H:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);

    private TodayText() {
    }

    /** "+1,23 %"; what rounds to nothing carries no sign. */
    public static String percent(double value) {
        return signed(value, 2) + " %";
    }

    /** "+1,23" with this many decimals; what rounds to nothing carries no sign. */
    public static String signed(double value, int decimals) {
        double scale = Math.pow(10, decimals);
        double rounded = Math.round(value * scale) / scale;
        return (rounded > 0 ? "+" : rounded < 0 ? "−" : "") + number(Math.abs(rounded), decimals);
    }

    /** "24.310,55". */
    public static String number(double value, int decimals) {
        String text = new DecimalFormat("#,##0" + (decimals > 0 ? "." + "0".repeat(decimals) : ""),
                DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
        return text.startsWith("-") ? "−" + text.substring(1) : text;
    }

    /** A price per unit with its currency: "52,30 €"; below one unit with four decimals. */
    public static String price(BigDecimal value, String currency) {
        if (value == null) return "";
        return number(value.doubleValue(), Math.abs(value.doubleValue()) < 1 ? 4 : 2) + sign(currency);
    }

    /** "12.345,60 €". */
    public static String money(double value, String currency) {
        return number(value, 2) + sign(currency);
    }

    /** "+123,40 €". */
    public static String gain(double value, String currency) {
        return signed(value, 2) + sign(currency);
    }

    private static String sign(String currency) {
        if (currency == null || currency.isBlank()) return "";
        return switch (currency.strip().toUpperCase(Locale.ROOT)) {
            case "EUR" -> " €";
            case "USD" -> " $";
            case "GBP" -> " £";
            case "PTS", "PKT", "XXP", "XXX", "POINTS" -> "";
            default -> " " + currency.strip();
        };
    }

    /** "14:30". */
    public static String time(LocalTime time) {
        return TIME.format(time);
    }

    /** The German time of day of a moment: "14:30". */
    public static String time(Instant at) {
        return time(at.atZone(TodayMoment.ZONE).toLocalTime());
    }

    /** "Mittwoch, 30. Dezember". */
    public static String day(LocalDate day) {
        return DAY.format(day);
    }

    /** "Montag". */
    public static String weekday(LocalDate day) {
        return day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMANY);
    }

    /** "Mo". */
    public static String shortWeekday(LocalDate day) {
        return day.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.GERMANY).replace(".", "");
    }

    /** A day in the future as one says it: "heute", "morgen", "am Montag", "am 14. Januar". */
    public static String ahead(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        if (days == 0) return "heute";
        if (days == 1) return "morgen";
        return days > 1 && days < 7 ? "am " + weekday(day) : "am " + DATE.format(day);
    }

    /** A day in the past as one says it: "heute", "gestern", "am Freitag", "am 14. Januar". */
    public static String ago(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(day, today);
        if (days == 0) return "heute";
        if (days == 1) return "gestern";
        return days > 1 && days < 7 ? "am " + weekday(day) : "am " + DATE.format(day);
    }

    /** When something was known: "21:43 Uhr", "gestern, 21:43 Uhr", "Freitag, 21:43 Uhr", "14. Januar, 21:43 Uhr". */
    public static String moment(Instant at, LocalDate today) {
        LocalDate day = at.atZone(TodayMoment.ZONE).toLocalDate();
        String said = ago(day, today).replaceFirst("^am ", "");
        return ("heute".equals(said) ? "" : said + ", ") + time(at) + " Uhr";
    }

    /** What is printed on a share certificate and says nothing to a reader: "o.N.", "Namens-Aktien", "DL-,001". */
    private static final Pattern PAPER = Pattern.compile("\\s+(o\\.\\s?N\\.?|vink\\.?|NA|INH\\.?|(DL|EO|LS|SF|SK|DK|NK|YN|HD|CD|AD)\\s?-?[.,]?\\d[\\d.,]*"
            + "|(Registered|Reg\\.|Bearer) (Shs|Shares).*|(vink\\.\\s*)?Namens-?(Stamm|Vorzugs)?-?aktien.*|Inhaber-?(Stamm|Vorzugs)?-?aktien.*|Aandelen.*|Act(ions)?\\.? (Nom|Port)\\..*)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** The name of a security as one says it: "Demo Industrie AG Namens-Aktien o.N." becomes "Demo Industrie AG". */
    public static String name(String name) {
        String text = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        while (true) {
            var paper = PAPER.matcher(text);
            if (!paper.find() || paper.start() == 0) return text;
            text = text.substring(0, paper.start()).strip();
        }
    }

    /** With a capital at the start. */
    public static String capital(String words) {
        return words == null || words.isEmpty() ? "" : words.substring(0, 1).toUpperCase(Locale.GERMANY) + words.substring(1);
    }
}
