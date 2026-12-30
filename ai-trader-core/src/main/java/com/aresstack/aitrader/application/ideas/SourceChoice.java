package com.aresstack.aitrader.application.ideas;

/** What the user decided about one idea source; without a word from the user its results decide. */
public enum SourceChoice {
    AUTOMATIC("Nach Ergebnis"),
    FULL("Immer voll"),
    HALF("Halbes Gewicht"),
    OFF("Aus");

    private final String label;

    SourceChoice(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
