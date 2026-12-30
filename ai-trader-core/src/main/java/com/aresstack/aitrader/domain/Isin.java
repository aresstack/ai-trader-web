package com.aresstack.aitrader.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * ISO 6166 International Securities Identification Number: two letters for the country, nine characters of
 * the national number, one check digit. Germany's national number is the WKN with three zeros in front.
 */
public final class Isin {
    private static final Pattern SHAPE = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");

    private Isin() {
    }

    /** Whether {@code value} is a well-formed ISIN whose check digit matches (case and surrounding blanks ignored). */
    public static boolean valid(String value) {
        if (value == null) return false;
        String isin = value.strip().toUpperCase(Locale.ROOT);
        if (!SHAPE.matcher(isin).matches()) return false;
        // Letters become two digits (A=10 … Z=35), then the Luhn check over the digit string.
        StringBuilder digits = new StringBuilder();
        for (char c : isin.toCharArray()) {
            if (Character.isDigit(c)) digits.append(c);
            else digits.append(c - 'A' + 10);
        }
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (twice) {
                digit *= 2;
                if (digit > 9) digit -= 9;
            }
            sum += digit;
            twice = !twice;
        }
        return sum % 10 == 0;
    }

    /** The WKN inside a German ISIN; empty for any other country and for anything that is no ISIN. */
    public static String wkn(String value) {
        if (!valid(value)) return "";
        String isin = value.strip().toUpperCase(Locale.ROOT);
        return isin.startsWith("DE000") ? isin.substring(5, 11) : "";
    }

    /**
     * The part of an ISIN people tell papers apart by: without the country, the zeros in front and the check
     * digit. For display only, it no longer says which country the number belongs to; empty when it is no ISIN.
     */
    public static String shortForm(String value) {
        if (!valid(value)) return "";
        String wkn = wkn(value);
        return wkn.isEmpty() ? value.strip().toUpperCase(Locale.ROOT).substring(2, 11).replaceFirst("^0+(?=.)", "") : wkn;
    }
}
