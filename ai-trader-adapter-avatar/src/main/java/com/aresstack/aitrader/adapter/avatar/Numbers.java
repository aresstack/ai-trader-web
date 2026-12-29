package com.aresstack.aitrader.adapter.avatar;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Writes figures out the way a German voice says them, so that the mouth has the sounds of "vierundzwanzig" for
 * "24" and not two short guesses per digit.
 */
final class Numbers {
    private static final Pattern FIGURE = Pattern.compile("\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?|\\d+(?:,\\d+)?");
    private static final String[] ONES = {"null", "ein", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht",
            "neun", "zehn", "elf", "zwölf", "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn",
            "neunzehn"};
    private static final String[] TENS = {"", "", "zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig", "siebzig",
            "achtzig", "neunzig"};
    private static final String[] DIGITS = {"null", "eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben",
            "acht", "neun"};

    private Numbers() {
    }

    /** The text with every figure written out, and the signs a voice reads as words. */
    static String spelled(String text) {
        Matcher figures = FIGURE.matcher(text);
        StringBuilder spelled = new StringBuilder();
        while (figures.find()) {
            figures.appendReplacement(spelled, Matcher.quoteReplacement(" " + figure(figures.group()) + " "));
        }
        figures.appendTail(spelled);
        return spelled.toString().replace("%", " Prozent ").replace("€", " Euro ").replace("$", " Dollar ")
                .replace("&", " und ").replace("+", " plus ").replace("=", " gleich ");
    }

    private static String figure(String written) {
        String whole = written;
        String behind = "";
        int comma = written.indexOf(',');
        if (comma >= 0) {
            whole = written.substring(0, comma);
            behind = written.substring(comma + 1);
        }
        whole = whole.replace(".", "");
        StringBuilder words = new StringBuilder();
        if (whole.length() > 9 || (whole.length() > 1 && whole.startsWith("0"))) {
            // Too long for a number or written like a code: said digit by digit.
            for (char digit : whole.toCharArray()) words.append(DIGITS[digit - '0']).append(' ');
        } else {
            words.append(number(Integer.parseInt(whole)));
        }
        if (!behind.isEmpty()) {
            words.append(" Komma");
            for (char digit : behind.toCharArray()) words.append(' ').append(DIGITS[digit - '0']);
        }
        return words.toString().strip();
    }

    /** A number up to 999 999 999 in words. */
    static String number(int value) {
        if (value == 0) return "null";
        if (value == 1) return "eins";
        StringBuilder words = new StringBuilder();
        int millions = value / 1_000_000;
        int thousands = value / 1000 % 1000;
        int rest = value % 1000;
        if (millions == 1) words.append("eine Million ");
        else if (millions > 1) words.append(below1000(millions, false)).append(" Millionen ");
        if (thousands > 0) words.append(below1000(thousands, false)).append("tausend");
        if (rest > 0) words.append(below1000(rest, true));
        return words.toString().strip();
    }

    private static String below1000(int value, boolean last) {
        StringBuilder words = new StringBuilder();
        int hundreds = value / 100;
        int rest = value % 100;
        if (hundreds > 0) words.append(ONES[hundreds]).append("hundert");
        if (rest == 0) return words.toString();
        if (rest == 1) return words.append(last ? "eins" : "ein").toString();
        if (rest < 20) return words.append(ONES[rest]).toString();
        int ones = rest % 10;
        if (ones > 0) words.append(ONES[ones]).append("und");
        return words.append(TENS[rest / 10]).toString();
    }
}
