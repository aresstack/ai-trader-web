package demo.ui.fx.practice;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Optional;

/** Reads numbers as a German user types them, and writes them that way into entry fields. */
public final class Numbers {
    private Numbers() {
    }

    /**
     * "1.234,5", "1234,5" and "1234.5" are what they look like; "10.000" is ten thousand, because the dot
     * groups thousands where a comma separates the decimals.
     *
     * @return empty for an empty text
     * @throws NumberFormatException when it is no number
     */
    public static Optional<BigDecimal> read(String text) {
        String entered = text == null ? "" : text.strip().replace(" ", "").replace("\u00a0", "").replace("€", "");
        if (entered.isEmpty()) return Optional.empty();
        if (entered.contains(",")) entered = entered.replace(".", "").replace(',', '.');
        else if (entered.matches("[+-]?\\d{1,3}(\\.\\d{3})+")) entered = entered.replace(".", "");
        return Optional.of(new BigDecimal(entered));
    }

    /** A positive number, or empty for anything else. */
    public static Optional<BigDecimal> positive(String text) {
        try {
            return read(text).filter(value -> value.signum() > 0);
        } catch (NumberFormatException invalid) {
            return Optional.empty();
        }
    }

    /** For an entry field: no grouping, a comma, no trailing zeros. */
    public static String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    /** A price as people write it: "3,00", and "0,125" where it has more digits. */
    public static String price(BigDecimal value) {
        if (value == null) return "";
        BigDecimal shortest = value.stripTrailingZeros();
        return shortest.setScale(Math.max(2, shortest.scale())).toPlainString().replace('.', ',');
    }

    /** A sum of money, e.g. "10.000", and "10.000,50" where there are cents. */
    static String sum(BigDecimal value) {
        if (value == null) return "";
        boolean cents = value.stripTrailingZeros().scale() > 0;
        return new DecimalFormat(cents ? "#,##0.00" : "#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }
}
