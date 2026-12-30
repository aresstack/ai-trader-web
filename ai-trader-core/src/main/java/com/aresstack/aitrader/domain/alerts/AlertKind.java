package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One kind of alarm the program offers. Registered once ({@code AlertKinds}); the input strip, the storage and
 * the advisors' tools find everything they need here.
 */
public interface AlertKind {
    /** Headings in the list of kinds. */
    String PRICE = "Kurs", CHART = "Chart", NEWS = "Nachrichten und Termine", ORDERS = "Depot und Orders";

    /** Stays the same for ever; it is written into the stored alarms. */
    String id();

    /** As the drop-down shows it. */
    String label();

    String group();

    List<AlertField> fields();

    /** The same for one security, where the choices are its own: the lines drawn into its chart. */
    default List<AlertField> fields(Instrument instrument, Listing listing) {
        return fields();
    }

    /**
     * Makes the condition.
     *
     * @throws IllegalArgumentException with a message for the user when a setting is missing or makes no sense
     */
    AlertCondition read(Map<String, String> settings);

    /** Whether it watches a security. Without one it is about everything. */
    default boolean needsInstrument() {
        return true;
    }

    /** Whether it can be about one security at all; the hits of a saved search are not. */
    default boolean takesInstrument() {
        return true;
    }

    /** Whether the same settings make sense for every security of a list: 5 % down today does, a price does not. */
    default boolean takesList() {
        return takesInstrument();
    }

    /**
     * Why it cannot be had for this security, in a few words that stand in brackets behind its name, e.g. "nichts im
     * Depot"; empty when it can.
     *
     * @param instrument the security, or null where the kind needs none
     */
    default Optional<String> unavailable(Instrument instrument) {
        return Optional.empty();
    }

    /** @param listing the venue that is watched, or null while it is not known */
    default Optional<String> unavailable(Instrument instrument, Listing listing) {
        return unavailable(instrument);
    }

    /**
     * Why one choice does not go with the others, in a few words that stand in brackets behind it, e.g. "nur im
     * Tageschart"; empty when it does.
     *
     * @param settings as they would be with this choice
     * @param field    the setting it is about
     */
    default Optional<String> impossible(Map<String, String> settings, String field) {
        return Optional.empty();
    }

    /** Whether a note says more than its own settings do; a reminder consists of words already. */
    default boolean takesNote() {
        return true;
    }

    /** Whether it is usually meant for every time, not only for once. */
    default boolean repeats() {
        return false;
    }
}
