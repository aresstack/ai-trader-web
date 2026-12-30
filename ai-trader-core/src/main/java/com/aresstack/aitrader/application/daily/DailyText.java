package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Figures and days the way they stand in a sentence of a report. A number and its unit are tied together with a
 * space that never breaks, and so are the two halves of a date: a line does not end between them, and a voice
 * does not take the dot of "14. Januar" for the end of a sentence.
 */
public final class DailyText {
    /** The space that ties a number to what belongs to it. */
    static final String TIED = "\u00A0";
    /** A move smaller than this is no move worth a verb. */
    static final double STILL = 0.05;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d.'" + TIED + "'MMMM", Locale.GERMAN);
    private static final DateTimeFormatter DAY_AND_YEAR = DateTimeFormatter.ofPattern("d.'" + TIED + "'MMMM yyyy", Locale.GERMAN);
    private static final Pattern NUMBER_AND_UNIT = Pattern.compile("(?<=\\d) (?=(%|€|\\$|Uhr|Mio\\.|Mrd\\.|Bio\\.|Tsd\\.|Punkte))|(?<=(Mio|Mrd|Bio|Tsd)\\.) (?=[€$])");

    private DailyText() {
    }

    /** A move without its sign, e.g. "1,8 %"; the verb beside it says the direction. */
    static String percent(double percent) {
        double size = Math.abs(percent);
        return BriefingText.number(size, size >= 20 ? 0 : 1) + TIED + "%";
    }

    /** A move for a table, with its sign: "+0,3 %", "−4,2 %"; "±0 %" when there was none to speak of. */
    public static String signed(double percent) {
        if (Math.abs(percent) < STILL) return "±0" + TIED + "%";
        return (percent > 0 ? "+" : "−") + String.format(Locale.GERMAN, "%.1f", Math.abs(percent)) + TIED + "%";
    }

    /** A rate with two decimals, e.g. "4,12 %". */
    static String rate(double percent) {
        return BriefingText.number(BigDecimal.valueOf(percent).setScale(2, RoundingMode.HALF_UP), 2) + TIED + "%";
    }

    /** The level of an index: whole points above a thousand, e.g. "24.318". */
    static String level(BigDecimal value) {
        if (value == null) return "";
        return BriefingText.number(value, value.abs().compareTo(BigDecimal.valueOf(1000)) >= 0 ? 0 : 2);
    }

    /** A price with its currency, e.g. "128,40 €"; an index stands in points. */
    static String price(BigDecimal value, String currency) {
        boolean points = value != null && currency != null && !currency.isBlank() && CurrencyUnit.of(currency).isEmpty();
        return points ? level(value) + TIED + "Punkte" : tied(BriefingText.price(value, currency));
    }

    /** The same after "bei": "bei 24.318 Punkten". */
    static String at(BigDecimal value, String currency) {
        String price = price(value, currency);
        return price.endsWith("Punkte") ? price + "n" : price;
    }

    static String time(LocalTime time) {
        return (time.getMinute() == 0 ? String.valueOf(time.getHour())
                : time.getHour() + ":" + String.format(Locale.ROOT, "%02d", time.getMinute())) + TIED + "Uhr";
    }

    /** A day still to come: "heute", "morgen", "am Freitag" within the week, else "am 14. Januar". */
    static String coming(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        if (days == 0) return "heute";
        if (days == 1) return "morgen";
        if (days > 1 && days < 7) return "am " + weekday(day);
        return "am " + date(day, today);
    }

    /** A day that is over: "heute", "gestern", "am Freitag" within the week, else "am 14. Januar". */
    static String past(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(day, today);
        if (days == 0) return "heute";
        if (days == 1) return "gestern";
        if (days > 1 && days < 7) return "am " + weekday(day);
        return "am " + date(day, today);
    }

    static String date(LocalDate day, LocalDate today) {
        boolean near = day.getYear() == today.getYear() || Math.abs(ChronoUnit.DAYS.between(today, day)) < 180;
        return (near ? DAY : DAY_AND_YEAR).format(day);
    }

    static String weekday(LocalDate day) {
        return day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN);
    }

    /** A number of days in words, e.g. "noch 47 Tage", "noch einen Tag". */
    static String left(long days) {
        return days == 1 ? "noch einen Tag" : "noch " + days + TIED + "Tage";
    }

    /** "a, b und c". */
    static String list(List<String> items) {
        if (items.size() < 2) return items.isEmpty() ? "" : items.getFirst();
        return String.join(", ", items.subList(0, items.size() - 1)) + " und " + items.getLast();
    }

    /** The first letter as a capital, for the start of a sentence. */
    static String upper(String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.GERMAN) + text.substring(1);
    }

    /** The sentence with its full stop; an abbreviation at the end brings its own, as in "128 Tsd." */
    static String ended(String sentence) {
        return sentence.endsWith(".") ? sentence : sentence + ".";
    }

    /** Ties numbers to their units in a text written elsewhere. */
    static String tied(String text) {
        return text == null ? "" : NUMBER_AND_UNIT.matcher(text).replaceAll(TIED);
    }

    /** The same text with ordinary spaces, for searching and comparing. */
    public static String plain(String text) {
        return text == null ? "" : text.replace('\u00A0', ' ').replace('\u202F', ' ');
    }

    /** When the period of a report lies, as a sentence says it: "gestern", "heute", "in dieser Woche". */
    static String period(DailyKind kind) {
        return switch (kind) {
            case MORNING -> "gestern";
            case BEFORE_NEW_YORK, EVENING -> "heute";
            case WEEK -> "in dieser Woche";
        };
    }
}
