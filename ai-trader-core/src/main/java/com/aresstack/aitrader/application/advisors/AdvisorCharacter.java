package com.aresstack.aitrader.application.advisors;

import java.util.List;

/**
 * Who an advisor is as a person: what makes the three sound different although they share one brief. The
 * character only colours how an advisor speaks; facts, risks, the form of the answers and the ban on orders
 * come from {@link AdvisorBrief} and always go first. The texts are sent with every request, so they stay short.
 *
 * @param gender     how the advisor is spoken of; fits the portrait
 * @param background where the advisor comes from, in one or two sentences
 * @param nature     what the advisor is like, e.g. {@code diplomatisch, abwägend}
 * @param speech     how the advisor talks
 * @param quirks     small habits; at most one of them shows in an answer
 * @param voice      which voice speaks for the advisor on the phone and when an answer is read aloud: a name the
 *                   speech service knows; empty for its usual voice
 */
public record AdvisorCharacter(Gender gender, String background, String nature, String speech,
                               List<String> quirks, String voice) {
    public enum Gender {
        FEMALE("eine Frau"), MALE("ein Mann");

        private final String words;

        Gender(String words) {
            this.words = words;
        }
    }

    public AdvisorCharacter {
        if (gender == null) throw new IllegalArgumentException("Charakter ohne Geschlecht.");
        background = background == null ? "" : background.strip();
        nature = nature == null ? "" : nature.strip();
        speech = speech == null ? "" : speech.strip();
        quirks = quirks == null ? List.of() : List.copyOf(quirks);
        voice = voice == null ? "" : voice.strip();
    }

    /** The part of the brief that tells a model whom it plays; one short paragraph. */
    public String role() {
        StringBuilder role = new StringBuilder("Deine Rolle: Du bist ").append(gender.words)
                .append(" und sprichst von dir auch so.");
        if (!background.isEmpty()) role.append(' ').append(sentence(background));
        if (!nature.isEmpty()) role.append(" Dein Wesen: ").append(sentence(nature));
        if (!speech.isEmpty()) role.append(" So sprichst du: ").append(sentence(speech));
        if (!quirks.isEmpty()) {
            role.append(" Deine Eigenarten: ").append(sentence(String.join("; ", quirks)))
                    .append(" Zeig höchstens eine davon in einer Antwort, und nur, wenn sie passt.");
        }
        role.append(" Die Rolle färbt nur, wie du sprichst. Tatsachen, Unsicherheiten, Risiken und alles, was hier "
                + "sonst verlangt ist, gehen immer vor. Du drängst nie zum Kaufen oder Verkaufen, und du redest "
                + "nicht über deine Rolle, außer du wirst danach gefragt.");
        return role.toString();
    }

    private static String sentence(String text) {
        return text.endsWith(".") || text.endsWith("!") || text.endsWith("?") ? text : text + ".";
    }
}
