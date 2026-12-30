package com.aresstack.aitrader.application.currency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * The daily reference rates against the euro, for every day a central bank fixed them. A day without a
 * fixing (weekend, holiday) is answered by the fixing before it, as banks and tax offices do. Two other
 * currencies are crossed over the euro with the fixings of one and the same day. Nothing is guessed: before
 * the first fixing, long after the last one and for an unknown currency there is no rate.
 *
 * <p>Immutable and compact: one array of days for all currencies and one array of values each.
 */
public final class ReferenceRateTable {
    /** Longest gap a fixing may bridge: more than any run of bank holidays, less than a currency given up. */
    static final int LONGEST_GAP_DAYS = 10;
    /** So long the last fixing stands in for the present when newer ones could not be fetched. */
    static final int LONGEST_WITHOUT_NEWS_DAYS = 31;
    private static final String EURO = "EUR";
    private static final ReferenceRateTable EMPTY = new ReferenceRateTable("", new int[0], Map.of());

    private final String label;
    private final int[] days;
    private final Map<String, double[]> perEuro;

    /** One fixing: units of the target currency for one unit of the source currency on a day. */
    public record Fixing(LocalDate day, BigDecimal value) {
    }

    private ReferenceRateTable(String label, int[] days, Map<String, double[]> perEuro) {
        this.label = label;
        this.days = days;
        this.perEuro = perEuro;
    }

    /**
     * @param label   what the rates are, e.g. "Referenzkurs der EZB"
     * @param days    days with a fixing, ascending
     * @param perEuro units of each currency for one euro, in the order of the days; {@link Double#NaN} where none was fixed
     */
    public static ReferenceRateTable of(String label, List<LocalDate> days, Map<String, double[]> perEuro) {
        Objects.requireNonNull(label, "label");
        int[] numbers = days.stream().mapToInt(day -> Math.toIntExact(day.toEpochDay())).toArray();
        for (int i = 1; i < numbers.length; i++) {
            if (numbers[i] <= numbers[i - 1]) throw new IllegalArgumentException("Days must ascend.");
        }
        Map<String, double[]> values = new TreeMap<>();
        perEuro.forEach((currency, row) -> {
            if (row.length != numbers.length) throw new IllegalArgumentException("One value per day is required for " + currency + ".");
            values.put(currency, row.clone());
        });
        return new ReferenceRateTable(label, numbers, values);
    }

    public static ReferenceRateTable empty() {
        return EMPTY;
    }

    public String label() {
        return label;
    }

    public boolean isEmpty() {
        return days.length == 0;
    }

    /** The currencies with a rate against the euro, without the euro itself. */
    public Set<String> currencies() {
        return java.util.Collections.unmodifiableSet(perEuro.keySet());
    }

    public Optional<LocalDate> firstDay() {
        return isEmpty() ? Optional.empty() : Optional.of(LocalDate.ofEpochDay(days[0]));
    }

    public Optional<LocalDate> lastDay() {
        return isEmpty() ? Optional.empty() : Optional.of(LocalDate.ofEpochDay(days[days.length - 1]));
    }

    /** Takes one published rate; for a source that adds newer days to a table. */
    @FunctionalInterface
    public interface Reader {
        void rate(LocalDate day, String currency, double perEuro);
    }

    /** Every published rate, currency by currency. */
    public void forEach(Reader reader) {
        perEuro.forEach((currency, row) -> {
            for (int i = 0; i < row.length; i++) if (row[i] > 0) reader.rate(LocalDate.ofEpochDay(days[i]), currency, row[i]);
        });
    }

    /**
     * The rate that applied on a day: its fixing or the last one before it.
     *
     * @return empty for an unknown currency, before the first fixing, after a currency was given up, and for
     * a day too far after the last fixing
     */
    public Optional<Fixing> on(String from, String to, LocalDate day) {
        if (day == null || isEmpty() || !knows(from) || !knows(to)) return Optional.empty();
        int asked = Math.toIntExact(day.toEpochDay());
        int index = Arrays.binarySearch(days, asked);
        if (index < 0) index = -index - 2;
        if (index < 0) return Optional.empty();
        // At the end of the table fixings are missing because none was fetched yet, not because none exists.
        int patience = index == days.length - 1 ? LONGEST_WITHOUT_NEWS_DAYS : LONGEST_GAP_DAYS;
        if (asked - days[index] > patience) return Optional.empty();
        for (int i = index; i >= 0 && days[index] - days[i] <= LONGEST_GAP_DAYS; i--) {
            double source = value(from, i);
            double target = value(to, i);
            if (source > 0 && target > 0) return Optional.of(new Fixing(LocalDate.ofEpochDay(days[i]), ratio(source, target)));
        }
        return Optional.empty();
    }

    private boolean knows(String currency) {
        return EURO.equals(currency) || perEuro.containsKey(currency);
    }

    /** NaN where no rate was fixed; every comparison with it is false. */
    private double value(String currency, int index) {
        return EURO.equals(currency) ? 1 : perEuro.get(currency)[index];
    }

    /** From the published decimals, so that one euro in dollars is exactly the published number. */
    private static BigDecimal ratio(double source, double target) {
        BigDecimal numerator = BigDecimal.valueOf(target);
        return source == 1 ? numerator : numerator.divide(BigDecimal.valueOf(source), com.aresstack.aitrader.domain.currency.ExchangeRate.PRECISION);
    }
}
