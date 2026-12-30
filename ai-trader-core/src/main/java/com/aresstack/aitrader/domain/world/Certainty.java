package com.aresstack.aitrader.domain.world;

/** How sure a step from an event to a country, an industry or a company is. */
public enum Certainty {
    /** A report names it, or a published figure shows it for exactly this case. */
    PROVEN("belegt"),
    /** Usual connection with a source, but not shown for this very company. */
    LIKELY("wahrscheinlich"),
    /** Plausible, nothing more. */
    GUESS("Vermutung");

    private final String label;

    Certainty(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The weaker of two: a chain is as sure as its weakest link. */
    public Certainty and(Certainty other) {
        return ordinal() >= other.ordinal() ? this : other;
    }

    /** The stronger of two, when several independent paths lead to the same place. */
    public Certainty or(Certainty other) {
        return ordinal() <= other.ordinal() ? this : other;
    }
}
