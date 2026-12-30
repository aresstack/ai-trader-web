package com.aresstack.aitrader.domain.alerts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Prices and percentages the way the alarms write them. */
public final class AlertText {
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);

    private AlertText() {
    }

    /** "200,00 €", "24.300,50 Pkt."; small prices with up to four digits. */
    public static String price(BigDecimal value, String currency) {
        if (value == null) return "–";
        String unit = unit(currency);
        return unit.isEmpty() ? price(value) : price(value) + " " + unit;
    }

    public static String price(BigDecimal value) {
        if (value == null) return "–";
        return new DecimalFormat(value.abs().compareTo(BigDecimal.TEN) < 0 ? "#,##0.00##" : "#,##0.00", GERMAN)
                .format(value.setScale(4, RoundingMode.HALF_UP));
    }

    /** A price that was worked out, with no more digits than a venue would write. */
    public static BigDecimal rounded(BigDecimal price) {
        return price.setScale(price.abs().compareTo(BigDecimal.TEN) < 0 ? 4 : 2, RoundingMode.HALF_UP);
    }

    /** "€", "$", "Pkt."; other currencies keep their code. */
    public static String unit(String currency) {
        String code = currency == null ? "" : currency.strip().toUpperCase(Locale.ROOT);
        if (code.startsWith("PKT")) return "Pkt.";
        return switch (code) {
            case "EUR" -> "€";
            case "USD" -> "$";
            case "GBP" -> "£";
            default -> code;
        };
    }

    /** "1,2 %"; without a sign. */
    public static String percent(double value) {
        double size = Math.abs(value);
        return new DecimalFormat(size < 9.95 ? "0.0" : "0", GERMAN).format(size) + " %";
    }

    /** "+1,2 %" or "−3,1 %", with a real minus. */
    public static String signedPercent(double value) {
        String size = percent(value);
        if (size.equals("0,0 %")) return size;
        return (value < 0 ? "−" : "+") + size;
    }

    /** "5", "2,5": a number a user typed, as short as possible. */
    public static String number(BigDecimal value) {
        return new DecimalFormat("#,##0.####", GERMAN).format(value);
    }

    /**
     * A number as a setting keeps it, so that {@link #read} finds the very same one again: "1.234" would be more than a
     * thousand to a German reader, "1.2340" is not.
     */
    public static String plain(BigDecimal value) {
        return (value.scale() == 3 ? value.setScale(4) : value).toPlainString();
    }

    /**
     * Reads what a user or a model writes: "1.234,50", "1234.5", "200 €", "5 %".
     *
     * @throws IllegalArgumentException with a message for the user
     */
    public static BigDecimal read(String text, String what) {
        String digits = text == null ? "" : text.replaceAll("[^0-9.,\\-−+]", "").replace('−', '-');
        if (digits.startsWith("+")) digits = digits.substring(1);
        int comma = digits.lastIndexOf(','), point = digits.lastIndexOf('.');
        if (comma >= 0 && point >= 0) {
            digits = comma > point ? digits.replace(".", "").replace(',', '.') : digits.replace(",", "");
        } else if (comma >= 0) {
            digits = digits.replace(',', '.');
        } else if (point >= 0 && (digits.indexOf('.') != point || digits.length() - point == 4 && point <= 3 && !digits.startsWith("0"))) {
            // "24.300" means twenty-four thousand to a German reader, "1.234.567" can only be grouped.
            digits = digits.replace(".", "");
        }
        try {
            return new BigDecimal(digits);
        } catch (NumberFormatException unreadable) {
            throw new IllegalArgumentException(what + " fehlt oder ist keine Zahl.");
        }
    }

    /** As {@link #read}, and more than zero. */
    public static BigDecimal readPositive(String text, String what) {
        BigDecimal value = read(text, what);
        if (value.signum() <= 0) throw new IllegalArgumentException(what + " muss größer als null sein.");
        return value;
    }
}
