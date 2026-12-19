package com.aresstack.aitrader.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/** ISO 6166 International Securities Identification Number: syntax and check digit. */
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
}
