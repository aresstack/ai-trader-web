package com.aresstack.aitrader.application.analysts;

import java.util.Comparator;
import java.util.Objects;

/**
 * How a list of ratings is sorted. Rows without a value in the column stand at the end whichever way it is sorted;
 * among equals the newest comes first. Neither the age of a rating nor the number of forecasts shifts anything.
 *
 * @param reversed true after a second click on the same column
 */
public record RatingOrder(RatingColumn column, boolean reversed) {
    /** As the source lists them: the newest first. */
    public static final RatingOrder USUAL = new RatingOrder(RatingColumn.DATE, false);
    private static final Comparator<RatingRow> NEWEST = Comparator.comparing(RatingColumn::published, Comparator.nullsLast(Comparator.reverseOrder()));

    public RatingOrder {
        Objects.requireNonNull(column, "column");
    }

    /** The order after a click on a column head: another column in its usual direction, the same one the other way round. */
    public RatingOrder clicked(RatingColumn next) {
        return new RatingOrder(next, next == column && !reversed);
    }

    /** Whether the largest value stands on top. */
    public boolean falling() {
        return column.falling() != reversed;
    }

    public Comparator<RatingRow> comparator() {
        Comparator<RatingRow> known = falling() ? column.ascending().reversed() : column.ascending();
        Comparator<RatingRow> byValue = (one, other) -> {
            boolean left = column.known(one), right = column.known(other);
            return left && right ? known.compare(one, other) : Boolean.compare(right, left);
        };
        return byValue.thenComparing(NEWEST);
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
    public static RatingOrder of(String key) {
        if (key == null || key.isBlank()) return USUAL;
        boolean reversed = key.startsWith("-");
        try {
            return new RatingOrder(RatingColumn.valueOf(reversed ? key.substring(1) : key), reversed);
        } catch (IllegalArgumentException unknown) {
            return USUAL;
        }
    }
}
