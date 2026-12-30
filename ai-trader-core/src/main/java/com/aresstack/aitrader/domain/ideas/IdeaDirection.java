package com.aresstack.aitrader.domain.ideas;

/** Which way the price has to go for an idea to pay off. */
public enum IdeaDirection {
    RISING("steigende Kurse"),
    FALLING("fallende Kurse");

    private final String label;

    IdeaDirection(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** +1 when a higher price is a gain, -1 when a lower one is. */
    public int sign() {
        return this == RISING ? 1 : -1;
    }
}
