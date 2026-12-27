package com.aresstack.aitrader.application.advisors;

/** Hearing or speaking is not possible; the message is written for the user. */
public final class AdvisorVoiceException extends RuntimeException {
    public AdvisorVoiceException(String message) {
        super(message);
    }
}
