package com.aresstack.aitrader.domain.ideas;

/**
 * How long an idea is meant to be held. The number of trading days is the end of the idea: what has reached
 * neither target nor stop by then is closed at the day's price.
 */
public enum Horizon {
    DAYS("Tage", "einige Tage", 10),
    WEEKS("Wochen", "einige Wochen", 30),
    MONTHS("Monate", "einige Monate", 90);

    private final String label;
    private final String phrase;
    private final int sessions;

    Horizon(String label, String phrase, int sessions) {
        this.label = label;
        this.phrase = phrase;
        this.sessions = sessions;
    }

    public String label() {
        return label;
    }

    /** As it stands in a sentence: "einige Wochen". */
    public String phrase() {
        return phrase;
    }

    /** Trading days after which the idea ends by itself. */
    public int sessions() {
        return sessions;
    }

    /** Trading days in which one can still follow an idea of this length; afterwards it only runs on in the book. */
    public int freshSessions() {
        return Math.max(2, sessions / 6);
    }
}
