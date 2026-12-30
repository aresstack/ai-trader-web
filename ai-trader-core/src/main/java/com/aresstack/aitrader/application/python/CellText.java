package com.aresstack.aitrader.application.python;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** How one entry of a table reads in German; the window and the advisor's text show the same figure. */
public final class CellText {
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);

    private CellText() {
    }

    /**
     * @param value   a whole number stays one between others with decimals, like the count in a summary
     * @param digits  decimals of the column
     * @param grouped with a dot between the thousands, for a reader's eye; not for years and other numbers that only name something
     */
    public static String of(Object value, int digits, boolean grouped) {
        return switch (value) {
            case null -> "–";
            case Boolean flag -> flag ? "ja" : "nein";
            case Number number -> number(number, number instanceof Long || number instanceof Integer ? 0 : digits, grouped);
            default -> value.toString();
        };
    }

    private static String number(Number number, int digits, boolean grouped) {
        double value = number.doubleValue();
        // A chance of one in a million must not read as none at all.
        if (value != 0 && digits > 0 && Math.abs(value) < 0.5 * Math.pow(10, -digits)) return format("0.0E0", value).replace("E", "e");
        String text = format((grouped ? "#,##0" : "0") + (digits > 0 ? "." + "0".repeat(digits) : ""), number);
        return text.matches("-[0.,]+") ? text.substring(1) : text;
    }

    private static String format(String pattern, Object value) {
        return new DecimalFormat(pattern, GERMAN).format(value);
    }
}
