package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What has to happen for an alarm to go off: a price reached, an average crossed, a headline published. One
 * small class per kind. A new kind is such a class plus its {@link AlertKind}; nothing that keeps, checks,
 * stores or shows alarms has to change for it.
 *
 * <p>A condition holds only its settings. What it has to remember between two looks (the side of the mark the
 * price was on, the highest price so far) goes into the alarm's {@link AlertMemory}, so it survives a restart.
 */
public interface AlertCondition {
    /** Names the kind, e.g. {@code price}; finds the class again when an alarm is read from disk. */
    String kind();

    /** The settings as plain texts, in the words {@link AlertKind#read} takes. */
    Map<String, String> settings();

    /** What it waits for, short enough for a table: "unter 200,00 €", "RSI (14) über 70". */
    String text(Alert alert);

    /** Whom it is about where that is neither one security nor all of them, e.g. every one of a list; else empty. */
    default String about() {
        return "";
    }

    /** What has to be watched for it. */
    Set<AlertNeed> needs();

    /** Looks at what is known now and says whether it has just come true. */
    Finding check(Situation now);

    /** The price at which it goes off, where that is one price: the line in the chart. */
    default Optional<BigDecimal> mark(Situation now) {
        return Optional.empty();
    }

    /** How far it still is, for the list; empty when it cannot be said, e.g. for a headline. */
    default Optional<Distance> distance(Situation now) {
        return mark(now).flatMap(mark -> now.price().flatMap(spot -> Distance.of(spot.price(), mark)));
    }

    /**
     * The same condition with its mark at another price, after its line was dragged; empty when it has none to move.
     *
     * @param now the price now, or null while it is unknown
     */
    default Optional<AlertCondition> moved(BigDecimal price, BigDecimal now) {
        return Optional.empty();
    }

    /** Whether its line can be dragged. */
    default boolean movable() {
        return false;
    }

    /**
     * Where the price went when it went off: 1 up, -1 down, 0 when it is about no price or nobody can say. The
     * sound of the notice follows it. Usually measured from the price the alarm was set at.
     */
    default int went(Alert alert) {
        if (!needs().contains(AlertNeed.PRICE) || alert.last() == null) return 0;
        BigDecimal from = alert.createdPrice(), to = alert.last().price();
        return from == null || to == null ? 0 : to.compareTo(from);
    }

    /**
     * What the user should know because it is true at this moment already, as a sentence; it goes off only when it
     * becomes true anew. Empty when it is not.
     */
    default String already(Situation now) {
        return "";
    }

    /** What is missing to judge it now, in a few words for the user, e.g. "Einstandskurs fehlt"; empty when nothing is. */
    default String missing(Alert alert) {
        return "";
    }

    /** The same once prices and candles are there, e.g. "Kursverlauf zu kurz". */
    default String missing(Situation now) {
        return missing(now.alert());
    }

    /**
     * The venue whose price it follows when that is not the alarm's own, e.g. the underlying of a knock-out
     * product. Null while it is not known yet.
     */
    default Listing follows(Alert alert) {
        return alert.listing();
    }
}
