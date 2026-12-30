package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.Opinion.Level;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.ProductRules;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what somebody types about a share ("212", "+10 %", "in 3 Monaten", "30.3.") and writes it back the same way.
 * Whatever cannot be read is refused with a sentence for the user.
 */
public final class OpinionText {
    /** Times somebody usually thinks in. */
    public static final List<String> TERMS = List.of("1 Woche", "2 Wochen", "4 Wochen", "2 Monate", "3 Monate", "6 Monate", "1 Jahr");
    private static final int LONGEST_YEARS = 5;
    private static final Pattern SPAN = Pattern.compile("(\\d{1,4}|ein|eine|einem|einer|zwei|drei|vier|fünf|sechs|neun|zwölf)\\s*(t|tage?n?|w|wochen?|m|monate?n?|j|jahre?n?)");
    private static final Pattern DAY = Pattern.compile("(\\d{1,2})\\.\\s*(\\d{1,2})\\.?(?:\\s*(\\d{4}|\\d{2}))?");
    private static final Pattern NAMED_DAY = Pattern.compile("(\\d{1,2})\\.?\\s*([a-zä]{3,9})\\.?\\s*(\\d{4}|\\d{2})?");
    private static final Pattern MONTH = Pattern.compile("(anfang|mitte|ende)?\\s*([a-zä]{3,9})\\.?\\s*(\\d{4}|\\d{2})?");
    private static final Pattern YEAR = Pattern.compile("(?:ende\\s+)?(20\\d{2})");
    /** What may stand before a time without saying anything about it. */
    private static final Pattern BEFORE = Pattern.compile("^(?:(?:bis|in|am|zum|den|dem|spätestens|etwa|ungefähr)\\s+)+");
    private static final List<String> MONTHS = List.of("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("dd.MM.yy", Locale.GERMANY);
    private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter LONG_WITH_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);

    private OpinionText() {
    }

    // ── Levels ──────────────────────────────────────────────────

    /**
     * A price or a distance: "212", "212,50 $", "+10 %", "10%".
     *
     * @param ahead 1 when a distance without a sign means a higher price, -1 for a lower one
     * @throws IllegalArgumentException with a message for the user
     */
    public static Level level(String text, int ahead, String what) {
        String typed = text == null ? "" : text.strip().replace('−', '-');
        // What the field itself shows, "212 $ (+10 %)", is the price.
        int remark = typed.indexOf('(');
        if (remark > 0) typed = typed.substring(0, remark).strip();
        boolean signed = typed.startsWith("+") || typed.startsWith("-");
        if (!signed && !typed.endsWith("%")) return Level.at(AlertText.readPositive(typed, what));
        BigDecimal percent = AlertText.read(typed, what);
        if (!signed && ahead < 0) percent = percent.negate();
        if (percent.compareTo(BigDecimal.valueOf(-100)) <= 0) throw new IllegalArgumentException(what + " muss über null liegen.");
        if (percent.compareTo(BigDecimal.valueOf(1000)) > 0) throw new IllegalArgumentException(what + " ist zu weit weg.");
        return Level.away(percent);
    }

    /** "212 $", "96,50 €", "24.300 Pkt.": no decimals where there are none. */
    public static String price(BigDecimal price, String currency) {
        if (price == null) return "–";
        BigDecimal plain = price.setScale(price.abs().compareTo(BigDecimal.TEN) < 0 ? 4 : 2, RoundingMode.HALF_UP).stripTrailingZeros();
        String number = new DecimalFormat(plain.scale() <= 0 ? "#,##0" : "#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(plain);
        String unit = AlertText.unit(currency);
        return unit.isEmpty() ? number : number + " " + unit;
    }

    /** How far a level is from the present price, e.g. "+10 %"; empty at the price itself. */
    public static String distance(BigDecimal level, BigDecimal now) {
        if (level == null || now == null || now.signum() <= 0) return "";
        double percent = (level.doubleValue() / now.doubleValue() - 1) * 100;
        String size = new DecimalFormat(Math.abs(percent) < 9.95 ? "0.#" : "0", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(Math.abs(percent));
        return size.equals("0") ? "" : (percent < 0 ? "−" : "+") + size + " %";
    }

    /** "212 $ (+10 %)". */
    public static String level(BigDecimal level, BigDecimal now, String currency) {
        String distance = distance(level, now);
        return price(level, currency) + (distance.isEmpty() ? "" : " (" + distance + ")");
    }

    // ── Time ────────────────────────────────────────────────────

    /**
     * Calendar days until "3 Monate", "in 6 Wochen", "10 Tage", "30.3.", "30. März 2027" or "2027-03-30". A month
     * without a day, "bis Juni", means until it is over.
     *
     * @throws IllegalArgumentException with a message for the user
     */
    public static int days(String text, LocalDate today) {
        String typed = text == null ? "" : BEFORE.matcher(text.strip().toLowerCase(Locale.GERMANY)).replaceFirst("");
        LocalDate day;
        try {
            day = day(typed, today);
        } catch (DateTimeException impossible) {
            throw new IllegalArgumentException("Diesen Tag gibt es nicht.");
        }
        if (!day.isAfter(today)) throw new IllegalArgumentException("Der Tag muss in der Zukunft liegen.");
        if (day.isAfter(today.plusYears(LONGEST_YEARS))) throw new IllegalArgumentException("Weiter als fünf Jahre schaut die Suche nicht voraus.");
        return (int) ChronoUnit.DAYS.between(today, day);
    }

    private static LocalDate day(String typed, LocalDate today) {
        Matcher year = YEAR.matcher(typed);
        if (year.matches()) return LocalDate.of(Integer.parseInt(year.group(1)), 12, 31);
        if (typed.matches("\\d{1,4}")) return today.plusDays(Integer.parseInt(typed));
        if (typed.matches("\\d{4}-\\d{2}-\\d{2}")) return LocalDate.parse(typed);
        switch (typed) {
            case "morgen": return today.plusDays(1);
            case "übermorgen": return today.plusDays(2);
            case "nächste woche", "nächster woche": return today.plusWeeks(1);
            case "nächsten monat", "nächstem monat": return today.plusMonths(1);
            case "ein vierteljahr", "einem vierteljahr", "vierteljahr", "ein quartal", "einem quartal": return today.plusMonths(3);
            case "ein halbes jahr", "einem halben jahr", "halbes jahr": return today.plusMonths(6);
            case "monatsende", "ende des monats": return end(YearMonth.from(today), 1, today);
            case "jahresende", "ende des jahres", "jahreswechsel": return end(YearMonth.of(today.getYear(), 12), 12, today);
            default: break;
        }
        Matcher span = SPAN.matcher(typed);
        if (span.matches()) {
            int count = count(span.group(1));
            return switch (span.group(2).charAt(0)) {
                case 't' -> today.plusDays(count);
                case 'w' -> today.plusWeeks(count);
                case 'm' -> today.plusMonths(count);
                default -> today.plusYears(count);
            };
        }
        Matcher date = DAY.matcher(typed);
        if (date.matches()) return next(Integer.parseInt(date.group(1)), Integer.parseInt(date.group(2)), date.group(3), today);
        Matcher named = NAMED_DAY.matcher(typed);
        if (named.matches() && month(named.group(2)) > 0) return next(Integer.parseInt(named.group(1)), month(named.group(2)), named.group(3), today);
        Matcher whole = MONTH.matcher(typed);
        if (whole.matches() && month(whole.group(2)) > 0) {
            int month = month(whole.group(2));
            if ("anfang".equals(whole.group(1))) return next(5, month, whole.group(3), today);
            if ("mitte".equals(whole.group(1))) return next(15, month, whole.group(3), today);
            return whole.group(3) != null ? YearMonth.of(year(whole.group(3)), month).atEndOfMonth() : end(YearMonth.of(today.getYear(), month), 12, today);
        }
        throw new IllegalArgumentException("Bis wann? Zum Beispiel „3 Monate“, „Ende Juni“ oder „30.3.“");
    }

    /** The last day of a month; when that is over already, so many months later. */
    private static LocalDate end(YearMonth month, int later, LocalDate today) {
        LocalDate last = month.atEndOfMonth();
        return last.isAfter(today) ? last : month.plusMonths(later).atEndOfMonth();
    }

    /** The number of a month by its name, "juni", "jun" or "sept"; 0 for any other word. */
    private static int month(String word) {
        String name = word.equals("mrz") || word.startsWith("maerz") || word.equals("mar") ? "märz" : word;
        for (int i = 0; i < MONTHS.size(); i++) if (MONTHS.get(i).startsWith(name)) return i + 1;
        return 0;
    }

    private static int year(String digits) {
        return Integer.parseInt(digits) + (digits.length() == 2 ? 2000 : 0);
    }

    /** Without a year the next such day is meant. */
    private static LocalDate next(int day, int month, String year, LocalDate today) {
        if (year != null) return LocalDate.of(year(year), month, day);
        LocalDate date = LocalDate.of(today.getYear(), month, day);
        return date.isAfter(today) ? date : date.plusYears(1);
    }

    private static int count(String word) {
        return switch (word) {
            case "ein", "eine", "einem", "einer" -> 1;
            case "zwei" -> 2;
            case "drei" -> 3;
            case "vier" -> 4;
            case "fünf" -> 5;
            case "sechs" -> 6;
            case "neun" -> 9;
            case "zwölf" -> 12;
            default -> Integer.parseInt(word);
        };
    }

    /** "10 Tage", "4 Wochen", "3 Monate", "1 Jahr", and the day itself when no such name fits. */
    public static String term(int days, LocalDate today) {
        LocalDate end = today.plusDays(days);
        if (days == 1) return "1 Tag";
        if (days == 7) return "1 Woche";
        if (days % 7 == 0 && days <= 56) return days / 7 + " Wochen";
        if (days < 14) return days + " Tage";
        for (int months = 1; months <= 12 * LONGEST_YEARS; months++) {
            if (!today.plusMonths(months).equals(end)) continue;
            if (months % 12 == 0) return months == 12 ? "1 Jahr" : months / 12 + " Jahre";
            return months == 1 ? "1 Monat" : months + " Monate";
        }
        return SHORT.format(end);
    }

    /** The same for a time nobody chose, e.g. the usual holding time: about "4 Monate" says more than a day. */
    public static String about(int days) {
        return days == 1 ? "1 Tag" : ProductRules.span(days);
    }

    /** The time as part of a sentence: "in 3 Monaten", "in 1 Woche", "bis 16.01.27". */
    public static String within(String term) {
        if (term.matches("\\d{2}\\.\\d{2}\\.\\d{2}")) return "bis " + term;
        return "in " + (term.endsWith("Tage") || term.endsWith("Monate") || term.endsWith("Jahre") ? term + "n" : term);
    }

    /** "30.03.27". */
    public static String shortDay(LocalDate day) {
        return SHORT.format(day);
    }

    /** "30. März", with the year as soon as another one could be meant. */
    public static String day(LocalDate day, LocalDate today) {
        return (day.isBefore(today.plusMonths(11)) ? LONG : LONG_WITH_YEAR).format(day);
    }
}
