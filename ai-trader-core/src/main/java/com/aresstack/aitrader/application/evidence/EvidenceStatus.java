package com.aresstack.aitrader.application.evidence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * How far the measurement is.
 *
 * @param done       shares worked through in the current run
 * @param total      shares of the current run; 0 when none is running
 * @param securities shares behind the results that can be read now
 * @param newestDay  newest trading day in these results; null when there are none
 * @param measuredAt when these results were computed; null when there are none
 * @param message    what holds the measurement up, for the reader; empty when nothing does
 */
public record EvidenceStatus(State state, int done, int total, int securities, LocalDate newestDay, Instant measuredAt,
                             String message) {
    public enum State {
        /** No daily prices to measure on yet. */
        WAITING("Wartet auf Tageskurse"),
        MEASURING("Misst"),
        /** Everything collected so far is measured. */
        READY("Gemessen"),
        /** Stopped by the user or because of a problem; the message says which. */
        PAUSED("Angehalten");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static final EvidenceStatus NOTHING = new EvidenceStatus(State.WAITING, 0, 0, 0, null, null, "");

    public EvidenceStatus {
        Objects.requireNonNull(state, "state");
        message = message == null ? "" : message.strip();
    }

    /** True once there are results to read, whatever the measurement is doing now. */
    public boolean hasResults() {
        return measuredAt != null;
    }
}
