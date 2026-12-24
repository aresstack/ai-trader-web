package com.aresstack.aitrader.application.advisors;

import java.time.Instant;

/**
 * One line of a conversation with an advisor.
 *
 * @param number counts the messages of the desk from 1; later messages have higher numbers
 */
public record AdvisorMessage(long number, String advisorId, Speaker speaker, String text, Instant time) {
    public enum Speaker { USER, ADVISOR }

    public AdvisorMessage {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Leere Nachricht.");
        text = text.strip();
    }
}
