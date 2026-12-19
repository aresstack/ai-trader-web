package com.aresstack.aitrader.analysis.drawing;

/** Stroke pattern of a drawing. */
public enum LineDash {
    SOLID("Durchgezogen"),
    DASHED("Gestrichelt"),
    DOTTED("Gepunktet");

    private final String label;

    LineDash(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
