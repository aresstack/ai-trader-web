package com.aresstack.aitrader.domain.evidence;

/** What the measurement says about a signal, independent of what the textbook expects of it. */
public enum Verdict {
    /** The price did better than usual, in the period of the search and again in the later check. */
    BETTER("messbar besser als üblich"),
    /** The price did worse than usual, in the period of the search and again in the later check. */
    WORSE("messbar schlechter als üblich"),
    /** Enough cases, but no difference that would stand the check. */
    NO_DIFFERENCE("kein messbarer Unterschied"),
    /** Too few cases, or cases from too few stretches of time, to say anything. */
    TOO_FEW("zu wenige Fälle");

    private final String label;

    Verdict(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
