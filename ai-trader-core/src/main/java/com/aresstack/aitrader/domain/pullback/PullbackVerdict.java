package com.aresstack.aitrader.domain.pullback;

import java.util.Objects;

/**
 * What to make of a fall, always with the reason. It is said in words, never as a colour.
 *
 * @param reason the main reason in half a sentence
 */
public record PullbackVerdict(Stance stance, String reason) {
    public enum Stance {
        LOOK("einen Blick wert"),
        WAIT("abwarten"),
        AVOID("Finger weg"),
        /** The price is lower, but nobody lost anything: a dividend or a split. */
        NO_LOSS("kein echter Verlust");

        private final String label;

        Stance(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public PullbackVerdict {
        Objects.requireNonNull(stance, "stance");
        reason = reason == null ? "" : reason.strip();
    }

    /** "abwarten: fällt noch". */
    public String text() {
        return reason.isEmpty() ? stance.label() : stance.label() + ": " + reason;
    }
}
