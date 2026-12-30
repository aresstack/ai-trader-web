package com.aresstack.aitrader.application.daily;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads every quantity out of a German text: numbers with their unit, clock times, dates and numbers written as
 * words. Two texts state the same figure when value and unit agree, however each of them writes it.
 */
final class Figures {
    enum Unit {NONE, PERCENT, EURO, DOLLAR, MONEY, POINTS, DAYS, WEEKS, MONTHS, YEARS, TIMES, CLOCK, DATE}

    /**
     * @param value the amount without its sign, scaled to units: "1,2 Mrd." is 1200000000; a clock time is hours
     *              times 100 plus minutes, a date the month times 100 plus the day
     * @param sign  1 or -1 when the text writes a sign in front, otherwise 0
     */
    record Figure(BigDecimal value, Unit unit, int sign, int begin, int end) {
        boolean same(Figure other) {
            if (value.compareTo(other.value) != 0) return false;
            if (unit == other.unit) return true;
            // A bare number is what a sentence says when the unit is clear from what stands around it.
            boolean time = unit == Unit.CLOCK || unit == Unit.DATE || other.unit == Unit.CLOCK || other.unit == Unit.DATE;
            return !time && (unit == Unit.NONE || other.unit == Unit.NONE);
        }
    }

    private static final String MONTHS = "Januar|Februar|März|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember";
    private static final List<String> MONTH_NAMES = List.of(MONTHS.toLowerCase(Locale.GERMAN).split("\\|"));
    private static final Pattern CLOCK = Pattern.compile("\\b([01]?\\d|2[0-4])(?:[:.]([0-5]\\d)\\s*Uhr\\b|:([0-5]\\d)\\b|\\s*Uhr\\b(?:\\s+([0-5]?\\d)\\b(?!\\s*(?:%|Prozent|Euro|Dollar|Punkt)))?)");
    private static final Pattern DATE = Pattern.compile("\\b([1-9]|[12]\\d|3[01])\\.\\s*(" + MONTHS + ")\\b(?:\\s+(?:19|20)\\d{2}\\b)?|\\b(0?[1-9]|[12]\\d|3[01])\\.(0?[1-9]|1[0-2])\\.(?:(?:19|20)?\\d{2}\\b)?");
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\d.,])([+−–-])?(\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?|\\d+(?:[.,]\\d+)?)(?![\\d])");
    private static final Pattern SCALE = Pattern.compile("^\\s*(Billionen|Billion|Bio\\.?|Milliarden|Milliarde|Mrd\\.?|Millionen|Million|Mio\\.?|Tausend|Tsd\\.?)(?![\\p{L}])", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIT = Pattern.compile("^[\\s-]*(%|Prozentpunkte?n?|Prozent|€|Euro|US-Dollar|\\$|Dollar|Franken|Pfund|Yen|Punkte?n?|Zähler|Tage?n?|Handelstage?n?|Wochen?|Monate?n?|Jahre?n?|[Mm]al|fach)(?![\\p{L}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    /** Numbers as words. "Ein" is an article and counts only in front of a unit. */
    private static final Map<String, String> WORDS = Map.ofEntries(Map.entry("null", "0"), Map.entry("zwei", "2"), Map.entry("drei", "3"), Map.entry("vier", "4"), Map.entry("fünf", "5"),
            Map.entry("sechs", "6"), Map.entry("sieben", "7"), Map.entry("acht", "8"), Map.entry("neun", "9"), Map.entry("zehn", "10"), Map.entry("elf", "11"), Map.entry("zwölf", "12"),
            Map.entry("fünfzehn", "15"), Map.entry("zwanzig", "20"), Map.entry("dreißig", "30"), Map.entry("vierzig", "40"), Map.entry("fünfzig", "50"), Map.entry("sechzig", "60"),
            Map.entry("siebzig", "70"), Map.entry("achtzig", "80"), Map.entry("neunzig", "90"), Map.entry("hundert", "100"), Map.entry("tausend", "1000"), Map.entry("dutzend", "12"),
            Map.entry("anderthalb", "1.5"), Map.entry("eineinhalb", "1.5"), Map.entry("zweieinhalb", "2.5"));
    /** Words that state how many times as much. */
    private static final Map<String, String> TIMES = Map.ofEntries(Map.entry("doppelt", "2"), Map.entry("doppelte", "2"), Map.entry("doppelten", "2"), Map.entry("zweimal", "2"), Map.entry("dreimal", "3"),
            Map.entry("viermal", "4"), Map.entry("fünfmal", "5"), Map.entry("zehnmal", "10"), Map.entry("zweifache", "2"), Map.entry("dreifache", "3"), Map.entry("dreifach", "3"), Map.entry("verdoppelt", "2"),
            Map.entry("verdoppelte", "2"), Map.entry("verdreifacht", "3"), Map.entry("verdreifachte", "3"), Map.entry("vervierfacht", "4"), Map.entry("halbiert", "0.5"), Map.entry("halbierte", "0.5"),
            Map.entry("hälfte", "0.5"), Map.entry("drittel", "0.33"), Map.entry("viertel", "0.25"), Map.entry("fünftel", "0.2"), Map.entry("zehntel", "0.1"));
    private static final Pattern WORD = Pattern.compile("[\\p{L}]+");

    private Figures() {
    }

    static List<Figure> of(String written) {
        String text = DailyText.plain(written);
        List<Figure> found = new ArrayList<>();
        boolean[] taken = new boolean[text.length()];
        Matcher clock = CLOCK.matcher(text);
        while (clock.find()) {
            String minutes = clock.group(2) != null ? clock.group(2) : clock.group(3) != null ? clock.group(3) : clock.group(4);
            int value = Integer.parseInt(clock.group(1)) * 100 + (minutes == null ? 0 : Integer.parseInt(minutes));
            add(found, taken, BigDecimal.valueOf(value), Unit.CLOCK, 0, clock.start(), clock.end());
        }
        Matcher date = DATE.matcher(text);
        while (date.find()) {
            int day = Integer.parseInt(date.group(1) != null ? date.group(1) : date.group(3));
            int month = date.group(2) != null ? MONTH_NAMES.indexOf(date.group(2).toLowerCase(Locale.GERMAN)) + 1 : Integer.parseInt(date.group(4));
            add(found, taken, BigDecimal.valueOf(month * 100L + day), Unit.DATE, 0, date.start(), date.end());
        }
        Matcher number = NUMBER.matcher(text);
        while (number.find()) {
            if (taken(taken, number.start(), number.end())) continue;
            BigDecimal value = value(number.group(2));
            int sign = number.group(1) == null ? 0 : number.group(1).equals("+") ? 1 : -1;
            measured(found, taken, text, value, sign, number.start(), number.end());
        }
        Matcher word = WORD.matcher(text);
        while (word.find()) {
            if (taken(taken, word.start(), word.end())) continue;
            String lower = word.group().toLowerCase(Locale.GERMAN);
            if (TIMES.containsKey(lower)) {
                add(found, taken, new BigDecimal(TIMES.get(lower)), Unit.TIMES, 0, word.start(), word.end());
            } else if (WORDS.containsKey(lower)) {
                measured(found, taken, text, new BigDecimal(WORDS.get(lower)), 0, word.start(), word.end());
            } else if (lower.matches("eine[mnrs]?|ein") && UNIT.matcher(text.substring(word.end())).lookingAt()) {
                Unit unit = unit(text.substring(word.end()));
                // "Ein Prozent" is a figure, "ein Tag im Minus" or "ein Jahr" is a way of speaking.
                if (unit == Unit.PERCENT || unit == Unit.EURO || unit == Unit.DOLLAR) measured(found, taken, text, BigDecimal.ONE, 0, word.start(), word.end());
            }
        }
        found.sort(Comparator.comparingInt(Figure::begin));
        return found;
    }

    private static void measured(List<Figure> found, boolean[] taken, String text, BigDecimal value, int sign, int begin, int end) {
        int stop = end;
        Matcher scale = SCALE.matcher(text.substring(stop));
        if (scale.find()) {
            String word = scale.group(1).toLowerCase(Locale.GERMAN);
            value = value.movePointRight(word.startsWith("bi") ? 12 : word.startsWith("mrd") || word.startsWith("milliard") ? 9 : word.startsWith("mi") ? 6 : 3);
            stop += scale.end();
        }
        Matcher measure = UNIT.matcher(text.substring(stop));
        Unit unit = Unit.NONE;
        if (measure.find()) {
            unit = unit(text.substring(stop));
            stop += measure.end();
        }
        add(found, taken, value, unit, sign, begin, stop);
    }

    private static Unit unit(String after) {
        Matcher measure = UNIT.matcher(after);
        if (!measure.find()) return Unit.NONE;
        String word = measure.group(1).toLowerCase(Locale.GERMAN);
        if (word.equals("%") || word.startsWith("prozent")) return Unit.PERCENT;
        if (word.equals("€") || word.equals("euro")) return Unit.EURO;
        if (word.equals("$") || word.endsWith("dollar")) return Unit.DOLLAR;
        if (word.equals("franken") || word.equals("pfund") || word.equals("yen")) return Unit.MONEY;
        if (word.startsWith("punkt") || word.equals("zähler")) return Unit.POINTS;
        if (word.startsWith("tag") || word.startsWith("handelstag")) return Unit.DAYS;
        if (word.startsWith("woche")) return Unit.WEEKS;
        if (word.startsWith("monat")) return Unit.MONTHS;
        if (word.startsWith("jahr")) return Unit.YEARS;
        return Unit.TIMES;
    }

    /** "24.318,50" and "24318.5" are one number; a dot before three digits groups thousands, any other one is a decimal point. */
    static BigDecimal value(String digits) {
        String text = digits;
        if (text.contains(",")) text = text.replace(".", "").replace(',', '.');
        else if (text.matches("\\d{1,3}(\\.\\d{3})+")) text = text.replace(".", "");
        return new BigDecimal(text).stripTrailingZeros();
    }

    private static void add(List<Figure> found, boolean[] taken, BigDecimal value, Unit unit, int sign, int begin, int end) {
        if (taken(taken, begin, begin + 1)) return;
        found.add(new Figure(value, unit, sign, begin, end));
        for (int i = begin; i < Math.min(end, taken.length); i++) taken[i] = true;
    }

    private static boolean taken(boolean[] taken, int begin, int end) {
        for (int i = begin; i < Math.min(end, taken.length); i++) if (taken[i]) return true;
        return false;
    }
}
