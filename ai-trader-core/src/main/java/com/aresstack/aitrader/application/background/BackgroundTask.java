package com.aresstack.aitrader.application.background;

import java.time.Duration;
import java.util.Objects;

/**
 * One piece of work the program gives a language model by itself, e.g. translating headlines or putting a
 * finished calculation into words.
 *
 * @param purpose      what it is for, as the user reads it in the list of costs, e.g. "Nachrichten übersetzen"
 * @param brief        who the model is and what form the answer takes
 * @param material     what it works on; the model knows nothing else
 * @param answerTokens the answer ends here at the latest; a token is about three to four letters
 * @param thorough     asks the larger model for thorough work instead of the fast one, where one is chosen
 * @param wished       the user has just asked for exactly this and was told what it costs: it is counted, but the
 *                     daily limit does not stop it
 * @param keep         so long the answer to the very same question is used again without asking anybody
 */
public record BackgroundTask(String purpose, String brief, String material, int answerTokens, boolean thorough, boolean wished, Duration keep) {
    private static final int USUAL_ANSWER = 800;

    public BackgroundTask {
        if (purpose == null || purpose.isBlank()) throw new IllegalArgumentException("Wofür die KI arbeitet, muss für den Nutzer dastehen.");
        purpose = purpose.strip();
        brief = Objects.requireNonNullElse(brief, "");
        material = Objects.requireNonNullElse(material, "");
        if (answerTokens < 1) throw new IllegalArgumentException("answerTokens");
        keep = keep == null || keep.isNegative() ? Duration.ZERO : keep;
    }

    public static BackgroundTask of(String purpose, String brief, String material) {
        return new BackgroundTask(purpose, brief, material, USUAL_ANSWER, false, false, Duration.ofDays(1));
    }

    public BackgroundTask answer(int tokens) {
        return new BackgroundTask(purpose, brief, material, tokens, thorough, wished, keep);
    }

    public BackgroundTask withThoroughModel() {
        return new BackgroundTask(purpose, brief, material, answerTokens, true, wished, keep);
    }

    public BackgroundTask wishedByUser() {
        return new BackgroundTask(purpose, brief, material, answerTokens, thorough, true, keep);
    }

    public BackgroundTask keepFor(Duration duration) {
        return new BackgroundTask(purpose, brief, material, answerTokens, thorough, wished, duration);
    }

    /** Tokens of the question, estimated rather high: German text has about three letters to a token. */
    int questionTokens() {
        return (brief.length() + material.length()) / 3 + 20;
    }
}
