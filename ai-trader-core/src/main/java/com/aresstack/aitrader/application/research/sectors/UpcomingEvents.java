package com.aresstack.aitrader.application.research.sectors;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * The next known event per symbol, so sector comparison and market map can mark stocks with
 * upcoming results. Filled by the event calendar; without one nothing is marked.
 */
public interface UpcomingEvents {
    /**
     * @param label  what happens, e.g. "Quartalszahlen"
     * @param timing when on the day as far as known, e.g. "vorbörslich"; empty when unknown
     */
    record Event(LocalDate date, String label, String timing) {
        public Event {
            Objects.requireNonNull(date, "date");
            label = label == null || label.isBlank() ? "Termin" : label;
            timing = timing == null ? "" : timing;
        }
    }

    /** The next event on or after {@code from}; empty when none is known, which is not "no event". */
    Optional<Event> next(String symbol, LocalDate from);

    static UpcomingEvents none() {
        return (symbol, from) -> Optional.empty();
    }
}
