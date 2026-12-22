package com.aresstack.aitrader.adapter.finviz.shared;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Finviz number cells: {@code 38.25B}, {@code 4.51%}, {@code 3,104,220}, {@code -2.14%} and
 * {@code -} for "no value". US notation: the point is the decimal separator.
 */
public final class FinvizNumbers {
    private FinvizNumbers() {
    }

    /**
     * The value in base units: thousands (K), millions (M), billions (B) and trillions (T) are
     * multiplied out, a percent sign is dropped (4.51% gives 4.51). Empty for a placeholder or text.
     */
    public static Optional<BigDecimal> parse(String cell) {
        if (cell == null) return Optional.empty();
        String text = cell.strip().replace(",", "");
        if (text.isEmpty() || text.equals("-") || text.equals("–")) return Optional.empty();
        if (text.endsWith("%")) text = text.substring(0, text.length() - 1);
        int scale = 0;
        if (!text.isEmpty()) {
            switch (Character.toUpperCase(text.charAt(text.length() - 1))) {
                case 'K' -> scale = 3;
                case 'M' -> scale = 6;
                case 'B' -> scale = 9;
                case 'T' -> scale = 12;
                default -> { }
            }
        }
        if (scale > 0) text = text.substring(0, text.length() - 1);
        try {
            return Optional.of(new BigDecimal(text.strip()).movePointRight(scale));
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
    }

    public static boolean percent(String cell) {
        return cell != null && cell.strip().endsWith("%");
    }
}
