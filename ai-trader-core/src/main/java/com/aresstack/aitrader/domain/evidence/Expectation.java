package com.aresstack.aitrader.domain.evidence;

/** Where the price should go after a signal by the usual reading; the measurement says whether it did. */
public enum Expectation {
    HIGHER("steigende Kurse"),
    LOWER("fallende Kurse"),
    /** The signal is read either way or not at all. */
    OPEN("keine Richtung");

    private final String label;

    Expectation(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
