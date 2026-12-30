package com.aresstack.aitrader.application.list;

import java.util.Comparator;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A column of a list, by which the list can be sorted. The columns of a list are the constants of an enum; which of them
 * it is sorted by, and which way round, says a {@link ListOrder}.
 *
 * @param <T> what stands in a row
 */
public interface ListColumn<T> {
    /** The name of the constant, by which a chosen order is kept. */
    String name();

    String label();

    /** What stands in the column, in one sentence. */
    String meaning();

    By<T> by();

    /** The order in words, e.g. "Neueste zuerst". */
    default String order(boolean reversed) {
        return reversed ? by().second() : by().first();
    }

    /**
     * The value of a row the list is sorted by.
     *
     * @param first     the order after a first click on the column, in words, e.g. "Neueste zuerst"
     * @param second    the order after a second one
     * @param falling   whether the first click puts the largest value on top: what people look for first
     * @param ascending the smallest value first; only for rows whose value is known
     * @param known     whether a row has a value here
     */
    record By<T>(String first, String second, boolean falling, Comparator<T> ascending, Predicate<T> known) {
        /** @param value of a row; null when it is not known */
        public static <T, V extends Comparable<? super V>> By<T> value(String first, String second, boolean falling, Function<T, V> value) {
            return new By<>(first, second, falling, Comparator.comparing(value), row -> value.apply(row) != null);
        }
    }
}
