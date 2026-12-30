package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.List;
import java.util.Set;

/**
 * A watchlist that fills itself, e.g. with what lies in the depot. The user cannot change what is on it, but can hide it and
 * put any of its values on a list of their own. Whoever has such a list registers it with {@link SmartLists}; it then stands
 * in every watchlist window beside the user's lists.
 */
public interface SmartList {
    /** Every id begins with it, so none is ever taken for a list of the user. */
    String PREFIX = "auto:";

    /** Who puts the values in order. */
    enum Order {
        /** The window, as the user has chosen it there. */
        WINDOW,
        /** The list itself: the values stand as they are handed over. */
        GIVEN,
        /** The price: what moves most today comes first. */
        MOVE
    }

    /** Stable key; a window remembers by it which list it shows. */
    String id();

    String name();

    /** Its name for a control too narrow for the whole one. */
    default String brief() {
        return name();
    }

    /** What is on it, in one sentence for a tooltip and the advisors. */
    String about();

    /** Its values as far as they are known, each listing once and in the group it belongs to. From memory, never waits. */
    List<WatchlistEntry> entries();

    /** Why nothing is on it, in one sentence; asked for only while that is so. */
    String nothing();

    default Order order() {
        return Order.WINDOW;
    }

    /** How many of its values are shown, counted from the first one of its order. */
    default int limit() {
        return Integer.MAX_VALUE;
    }

    /** Why this value stands on it: hints of these kinds come first there, unless something else needs attention today. */
    default Set<WatchHint.Symbol> reasons(WatchlistEntry entry) {
        return Set.of();
    }

    /** Whether it may bring values that stand on no list of the user yet, so that a star to take them over makes sense. */
    default boolean brings() {
        return true;
    }

    /**
     * Somebody looks at the list from now on. Only then it asks for what costs something, e.g. names from the broker.
     *
     * @param changed called on any thread whenever the entries may have changed
     */
    Subscription follow(Runnable changed);
}
