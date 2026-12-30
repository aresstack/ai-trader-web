package com.aresstack.aitrader.domain.briefing.daily;

import java.util.Objects;

/**
 * What became of a point an earlier report named.
 *
 * @param text the outcome as a whole sentence with its figures
 */
public record WatchOutcome(WatchPoint point, State state, String text) {
    public enum State {
        CAME_TRUE("eingetreten"), CAME_DIFFERENTLY("anders gekommen"), OPEN("noch offen");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public WatchOutcome {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(state, "state");
        text = text == null ? "" : text.strip();
    }
}
