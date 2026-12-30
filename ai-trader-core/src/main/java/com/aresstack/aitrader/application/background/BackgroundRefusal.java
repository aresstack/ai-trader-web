package com.aresstack.aitrader.application.background;

/**
 * No answer from a language model, and why. Whoever asked then shows what the program knows without one; the
 * message is a sentence for the user.
 */
public final class BackgroundRefusal extends RuntimeException {
    public enum Reason {
        /** The user does not want the program to ask by itself. */
        OFF,
        /** No model is set up or its key cannot be read. */
        NO_MODEL,
        /** Today's limit is used up. */
        LIMIT,
        /** The model was asked and did not answer. */
        FAILED
    }

    private final Reason reason;

    public BackgroundRefusal(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
