package com.aresstack.aitrader.analysis.derivative;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Read numbers, units, dates and ratios from cells in German notation, e.g. "25.000,00 EUR" or "17.12.27". */
final class GermanCells {
    private static final Pattern NUMBER = Pattern.compile("[-+]?\\d[\\d.]*(?:,\\d+)?|[-+]?,\\d+");
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4}|\\d{2})");
    private static final Pattern RATIO = Pattern.compile("(\\d[\\d.,]*)\\s*:\\s*(\\d[\\d.,]*)");
    private static final Pattern CURRENCY = Pattern.compile("\\b([A-Z]{3})\\b");

    private GermanCells() {
    }

    /** Parse the first number of a cell; a dot groups thousands and a comma starts the decimals. */
    static Optional<BigDecimal> number(String cell) {
        if (cell == null) return Optional.empty();
        Matcher matcher = NUMBER.matcher(cell);
        if (!matcher.find()) return Optional.empty();
        return parse(matcher.group());
    }

    private static Optional<BigDecimal> parse(String text) {
        String cleaned = text.strip();
        if (cleaned.contains(",")) {
            cleaned = cleaned.replace(".", "").replace(',', '.');
        } else if (cleaned.indexOf('.') != cleaned.lastIndexOf('.') || cleaned.matches("[-+]?\\d{1,3}\\.\\d{3}")) {
            // Read "1.000" and "1.000.000" as grouped thousands; German pages write decimals with a comma.
            cleaned = cleaned.replace(".", "");
        }
        try {
            return Optional.of(new BigDecimal(cleaned));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** Find a three-letter currency code in a cell; "Pkt.", "PKT" and other units give none. */
    static Optional<String> currency(String cell) {
        if (cell == null) return Optional.empty();
        Matcher matcher = CURRENCY.matcher(cell);
        while (matcher.find()) if (!matcher.group(1).equals("PKT")) return Optional.of(matcher.group(1));
        return Optional.empty();
    }

    /** Parse "17.12.27" or "17.12.2027"; "endlos" and other texts give none. */
    static Optional<LocalDate> date(String cell) {
        if (cell == null) return Optional.empty();
        Matcher matcher = DATE.matcher(cell);
        if (!matcher.find()) return Optional.empty();
        int year = Integer.parseInt(matcher.group(3));
        if (year < 100) year += 2000;
        try {
            return Optional.of(LocalDate.of(year, Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(1))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Whether the cell states a ratio as "pieces : underlying", e.g. "100 : 1". */
    static boolean colonRatio(String cell) {
        return cell != null && RATIO.matcher(cell).find();
    }

    /**
     * Read the units of the underlying per piece. "100 : 1" means one hundred pieces per underlying
     * and gives 0.01; a plain number such as "0,1" is taken as it stands.
     */
    static Optional<BigDecimal> ratio(String cell) {
        if (cell == null) return Optional.empty();
        Matcher matcher = RATIO.matcher(cell);
        if (matcher.find()) {
            Optional<BigDecimal> pieces = parse(matcher.group(1));
            Optional<BigDecimal> units = parse(matcher.group(2));
            if (pieces.isEmpty() || units.isEmpty() || pieces.get().signum() <= 0) return Optional.empty();
            return Optional.of(units.get().divide(pieces.get(), MathContext.DECIMAL64).stripTrailingZeros());
        }
        return number(cell).filter(value -> value.signum() > 0);
    }

    static String lower(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT);
    }
}
