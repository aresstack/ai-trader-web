package com.aresstack.aitrader.application.advisors;

/** The model could not answer; the message is written for the user and names no key. */
public final class AdvisorModelException extends RuntimeException {
    public AdvisorModelException(String message) {
        super(message);
    }
}
