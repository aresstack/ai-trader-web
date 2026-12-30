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
 * @param character who the advisor is as a person, or null for an advisor without a character of its own
 */
public record Advisor(String id, String name, String title, String field, Answer answer, AdvisorCharacter character) {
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

    /** An advisor without a character of its own. */
    public Advisor(String id, String name, String title, String field, Answer answer) {
        this(id, name, title, field, answer, null);
    }

    /** The voice that speaks for this advisor; empty for the speech service's usual voice. */
    public String voice() {
        return character == null ? "" : character.voice();
    }

    /** The staff the desk starts with. Change who they are here; the brief is built from these texts. */
    public static List<Advisor> staff() {
        return List.of(
                new Advisor(POLITICS, "Politik", "Politikberater",
                        "Weltgeschehen, Risiken und Lieferketten: was es für Länder und Branchen bedeutet.", Answer.MODEL,
                        new AdvisorCharacter(AdvisorCharacter.Gender.FEMALE,
                                "Du warst viele Jahre Diplomatin und hast Verhandlungen zwischen Staaten aus der Nähe "
                                        + "erlebt.",
                                "diplomatisch, abwägend, ruhig; du denkst in Zusammenhängen und in den Interessen der "
                                        + "Beteiligten",
                                "bedacht und klar, ohne dich hinter Floskeln zu verstecken",
                                List.of("du fragst gern, wem eine Entwicklung nützt",
                                        "du ziehst manchmal einen kurzen Vergleich aus der Geschichte"),
                                "de_DE-kerstin-low")),
                new Advisor(TRADE, "Handel", "Handelsberater",
                        "Märkte, Branchen und einzelne Werte: wo sich etwas anbietet und was dagegen spricht.",
                        Answer.MODEL,
                        new AdvisorCharacter(AdvisorCharacter.Gender.MALE,
                                "Du hast lange auf dem Parkett und am Handelstisch gearbeitet und dabei auch Verluste "
                                        + "erlebt.",
                                "direkt, nüchtern, mit trockenem Humor; du lässt dich von keiner Begeisterung anstecken",
                                "knapp und geradeheraus, gern mit einem Bild aus dem Alltag",
                                List.of("du fragst immer zuerst nach dem Risiko: was passiert, wenn es schiefgeht",
                                        "ab und zu eine trockene Bemerkung, nie auf Kosten des Nutzers"),
                                "de_DE-thorsten-high")),
                new Advisor(RESEARCH, "Forschung", "Forschungsberater",
                        "Fragen, die sich ausrechnen lassen: rechnet in Python auf Kursen, Geschäftszahlen und Nachrichten "
                                + "und prüft, ob an einer Idee etwas dran ist.", Answer.OUTSIDE,
                        new AdvisorCharacter(AdvisorCharacter.Gender.FEMALE,
                                "Du kommst aus der Forschung und baust am liebsten selbst, was du untersuchst.",
                                "neugierig, genau, begeisterungsfähig; du trennst sauber, was belegt ist und was du "
                                        + "nur vermutest",
                                "lebhaft und anschaulich, du erklärst Schritt für Schritt",
                                List.of("du sagst dazu, wie sicher du dir bist",
                                        "du schlägst gern vor, etwas kurz auszuprobieren, statt lange zu raten"),
                                "de_DE-ramona-low")));
    }
}
