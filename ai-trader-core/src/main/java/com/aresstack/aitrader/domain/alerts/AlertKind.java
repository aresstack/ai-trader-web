package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.Instrument;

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

    /** Why it cannot be had for this security, in a few words for the tooltip; empty when it can. */
    default Optional<String> unavailable(Instrument instrument) {
        return Optional.empty();
    }

    /** Whether it is usually meant for every time, not only for once. */
    default boolean repeats() {
        return false;
    }
}
