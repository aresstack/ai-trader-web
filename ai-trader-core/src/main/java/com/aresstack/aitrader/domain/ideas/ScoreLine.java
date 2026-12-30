package com.aresstack.aitrader.domain.ideas;

/** One line of the calculation that put an idea where it stands: what counted, and with how many points. */
public record ScoreLine(String text, int points) {
    public ScoreLine {
        text = text == null ? "" : text.strip();
    }
}
