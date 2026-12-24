package com.aresstack.aitrader.application.advisors;

import java.util.List;

/**
 * One member of the staff the user talks to, each with a field of its own, like the advisors of a strategy game.
 *
 * @param id     stable id, e.g. {@code politik}
 * @param name   what the tab says, e.g. {@code Politik}
 * @param title  the advisor's full title, e.g. {@code Politikberater}
 * @param field  one line on what to ask this advisor
 * @param answer who answers: a model inside the application, or someone outside it through the desk's tools
 */
public record Advisor(String id, String name, String title, String field, Answer answer) {
    public enum Answer {
        /** The language models chosen in the application. */
        MODEL,
        /**
         * A fast model of the application leads the conversation, and the thorough work can be handed to an
         * assistant outside the application instead of the large model.
         */
        OUTSIDE
    }

    public static final String POLITICS = "politik";
    public static final String TRADE = "handel";
    public static final String RESEARCH = "forschung";

    public Advisor {
        if (id == null || !id.matches("[a-z][a-z0-9_]{1,24}")) throw new IllegalArgumentException("Berater ohne Kennung.");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Berater ohne Namen.");
    }

    /** The staff the desk starts with. */
    public static List<Advisor> staff() {
        return List.of(
                new Advisor(POLITICS, "Politik", "Politikberater",
                        "Weltgeschehen, Risiken und Lieferketten: was es für Länder und Branchen bedeutet.", Answer.MODEL),
                new Advisor(TRADE, "Handel", "Handelsberater",
                        "Märkte, Branchen und einzelne Werte: wo sich etwas anbietet und was dagegen spricht.",
                        Answer.MODEL),
                new Advisor(RESEARCH, "Forschung", "Forschungsberater",
                        "Forscht und entwickelt mit dir: baut dieses Programm weiter. Eigene Auswertungen in Python "
                                + "kommen noch.", Answer.OUTSIDE));
    }
}
