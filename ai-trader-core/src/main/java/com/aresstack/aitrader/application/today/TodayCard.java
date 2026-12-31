package com.aresstack.aitrader.application.today;

import java.time.Duration;
import java.util.Optional;

/**
 * One card of the page "Heute". A feature registers its card at {@link TodayCards}; the page itself knows none.
 *
 * <p>{@link #load} answers with what is known now and starts fetching the rest in the background
 * ({@link TodayContent#pending()}), so that a slow source holds up neither its own card nor the others. It is called
 * on a background thread, again and again while the page is open, and shows the same content until something changed.
 */
public interface TodayCard {
    /** Names the card in what the user hides and moves; never changes. */
    String key();

    /** The heading, e.g. "Mein Depot". */
    String title();

    /** What the card shows and where it comes from, in one or two sentences; the tooltip of the heading. */
    default String meaning() {
        return "";
    }

    /** Where the heading leads: the window with the whole of it. */
    TodayTarget target();

    /** The place of the card at this time of day; the smallest number comes first. */
    int rank(DayPhase phase);

    /** How long its content stands before it is asked for again while somebody looks at the page. */
    default Duration every(DayPhase phase) {
        return Duration.ofSeconds(30);
    }

    /** Whether it lives on the broker's data. Without a connection such a card keeps its last content, see {@link #offline}. */
    default boolean needsBroker() {
        return false;
    }

    /**
     * What a card that {@link #needsBroker} can show without a connection: what is kept on this computer or published for
     * everybody. The content of the last login stays in front of it, unless this is from a later day. Every price in it says
     * which day it is from.
     *
     * @return with the moment its newest price was made, null when it has none; empty when there is nothing of that kind
     */
    default Optional<TodayStore.Stored> offline(TodayMoment moment) throws Exception {
        return Optional.empty();
    }

    /**
     * What there is to show at this moment. May throw; the card then keeps what it showed before.
     */
    TodayContent load(TodayMoment moment) throws Exception;

    /** Whether its content also fills the head of the page, see {@link TodayContent#sentence()}. Such a card is read even while the user has hidden it. */
    default boolean speaks() {
        return false;
    }

    /** The card came on the open page, or left it. A card that keeps something running for that starts and stops it here. */
    default void watched(boolean open) {
    }

    /** Whether the user can choose what the card shows, see {@link Selectable}. */
    interface Selectable extends TodayCard {
        /**
         * One thing that can be shown.
         *
         * @param missing why it does not show although it is chosen, in words for the user; empty when nothing is known against it
         */
        record Option(String key, String name, boolean shown, String missing) {
        }

        /** Everything that can be shown, the shown ones first and in their order. */
        java.util.List<Option> options();

        /** Shows exactly these, in this order. */
        void choose(java.util.List<String> keys);
    }
}
