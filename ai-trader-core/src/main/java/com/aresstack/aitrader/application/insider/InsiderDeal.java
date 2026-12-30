package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Function;

/**
 * One deal of an insider the way a reader counts it. A report names every part of an order on a line of its own; the
 * lines of one report about the same kind of deal on the same day are one deal, at their average price.
 *
 * @param parts  the lines it is made of, in the order of the report; never empty
 * @param shares all parts together; null when a part does not say how many
 * @param price  the average, weighted by the numbers; null when nothing was paid or a part does not say
 * @param value  what all parts cost together; null when a part does not say
 */
public record InsiderDeal(List<InsiderRecord> parts, BigDecimal shares, BigDecimal price, BigDecimal value) {
    /** What the lines of one deal have in common. */
    private record Key(String filing, String person, InsiderTransactionType type, String code, LocalDate day, boolean derivative) {
        static Key of(InsiderTransaction line) {
            return new Key(line.filingId(), line.personKey(), line.type(), line.code(), line.transactionDate(), line.derivative());
        }

        /** The same deal told once more: an exercise is reported for the shares that came and for the options that went. */
        boolean twin(Map<Key, ?> deals) {
            return derivative && type == InsiderTransactionType.OPTION_EXERCISE && deals.containsKey(new Key(filing, person, type, code, day, false));
        }
    }

    public InsiderDeal {
        parts = List.copyOf(parts);
        if (parts.isEmpty()) throw new IllegalArgumentException("Ein Geschäft ohne Meldung gibt es nicht.");
    }

    /** The deals of these report lines, in the order the lines come in. */
    public static List<InsiderDeal> of(List<InsiderRecord> records) {
        Map<Key, List<InsiderRecord>> deals = new LinkedHashMap<>();
        for (InsiderRecord record : records) deals.computeIfAbsent(Key.of(record.current()), key -> new ArrayList<>()).add(record);
        return deals.entrySet().stream().filter(deal -> !deal.getKey().twin(deals)).map(deal -> joined(deal.getValue())).toList();
    }

    private static InsiderDeal joined(List<InsiderRecord> parts) {
        BigDecimal shares = sum(parts, InsiderTransaction::shares), value = sum(parts, InsiderTransaction::value);
        boolean counted = shares != null && shares.signum() > 0;
        BigDecimal price = value != null && counted ? value.divide(shares, MathContext.DECIMAL64) : parts.size() == 1 ? parts.getFirst().current().price() : null;
        // Nobody knows yet what an announced sale will bring; its sum is only what the shares were worth that day.
        if (parts.getFirst().current().type() == InsiderTransactionType.PLANNED_SALE) price = null;
        return new InsiderDeal(parts, shares, price != null && price.signum() > 0 ? price : null, value);
    }

    /** Null as soon as one part does not say it: a sum with a gap would be a wrong one. */
    private static BigDecimal sum(List<InsiderRecord> parts, Function<InsiderTransaction, BigDecimal> number) {
        BigDecimal sum = BigDecimal.ZERO;
        for (InsiderRecord part : parts) {
            BigDecimal next = number.apply(part.current());
            if (next == null) return null;
            sum = sum.add(next);
        }
        return sum;
    }

    /** The line that stands for the deal: person, function, day and report are the same in all of them. */
    public InsiderTransaction line() {
        return parts.getFirst().current();
    }

    public InsiderTransactionType type() {
        return line().type();
    }

    /** Stays the same when the reports are read again. */
    public String id() {
        return line().filingId() + "#" + line().line();
    }

    /** When it was done or, for an announced sale, is to be done; without a day of its own it counts from the day of its report. */
    public LocalDate day() {
        return line().transactionDate() != null ? line().transactionDate() : reported();
    }

    /** The day its report came out. */
    public LocalDate reported() {
        return line().publishedAt().atZone(InsiderTrades.FILED).toLocalDate();
    }

    /** Shares bought with the person's own money. */
    public boolean purchase() {
        return type() == InsiderTransactionType.PURCHASE && !line().derivative();
    }

    /** Shares sold for the person's own account. */
    public boolean sale() {
        return type() == InsiderTransactionType.SALE && !line().derivative();
    }

    /** What the person holds afterwards; null when the report does not say it. */
    public BigDecimal after() {
        return parts.getLast().current().sharesAfter();
    }

    /**
     * By how much the holding grew or shrank, in percent of what was there before. Only said for a purchase or a sale
     * whose lines follow from one another: shares held directly and through a trust are counted apart in a report.
     */
    public OptionalDouble change() {
        if (!purchase() && !sale() || shares == null || after() == null) return OptionalDouble.empty();
        int sign = purchase() ? 1 : -1;
        BigDecimal left = null, before = null;
        for (InsiderRecord part : parts) {
            BigDecimal now = part.current().sharesAfter();
            if (now == null) return OptionalDouble.empty();
            BigDecimal start = sign > 0 ? now.subtract(part.current().shares()) : now.add(part.current().shares());
            if (left != null && left.compareTo(start) != 0) return OptionalDouble.empty();
            if (before == null) before = start;
            left = now;
        }
        return before == null || before.signum() <= 0 ? OptionalDouble.empty() : OptionalDouble.of(sign * shares.doubleValue() * 100 / before.doubleValue());
    }
}
