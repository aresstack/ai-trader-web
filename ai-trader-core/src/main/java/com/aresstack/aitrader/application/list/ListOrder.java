package com.aresstack.aitrader.application.list;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * How a list is sorted. Rows without a value in the column stand at the end whichever way it is sorted.
 *
 * @param reversed true after a second click on the same column
 * @param <T>      what stands in a row
 */
public record ListOrder<T, C extends ListColumn<T>>(C column, boolean reversed) {
    public ListOrder {
        Objects.requireNonNull(column, "column");
    }

    /** The order after a click on a column's name: another column in its usual direction, the same one the other way round. */
    public ListOrder<T, C> clicked(C next) {
        return new ListOrder<>(next, next == column && !reversed);
    }

    /** Whether the largest value stands on top. */
    public boolean falling() {
        return column.by().falling() != reversed;
    }

    /** @param equals decides among rows with the same value, and among those without one */
    public Comparator<T> comparator(Comparator<T> equals) {
        ListColumn.By<T> by = column.by();
        Comparator<T> known = falling() ? by.ascending().reversed() : by.ascending();
        Comparator<T> byValue = (one, other) -> {
            boolean left = by.known().test(one), right = by.known().test(other);
            return left && right ? known.compare(one, other) : Boolean.compare(right, left);
        };
        return byValue.thenComparing(equals);
    }

    /** The order in words, e.g. "Trefferquote: Beste zuerst". */
    public String label() {
        return column.label() + ": " + column.order(reversed);
    }

    /** For keeping it between two sessions. */
    public String key() {
        return reversed ? "-" + column.name() : column.name();
    }

    /** The kept order; the usual one for anything unreadable. */
    public static <T, C extends ListColumn<T>> ListOrder<T, C> of(String key, List<C> columns, ListOrder<T, C> usual) {
        if (key == null || key.isBlank()) return usual;
        boolean reversed = key.startsWith("-");
        String name = reversed ? key.substring(1) : key;
        return columns.stream().filter(column -> column.name().equals(name)).findFirst().map(column -> new ListOrder<T, C>(column, reversed)).orElse(usual);
    }
}
