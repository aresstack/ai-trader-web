package com.aresstack.aitrader.application.background;

/**
 * What a language model charges, in US dollars for a million tokens; a token is about three to four letters.
 *
 * @param question for what it is given to read; NaN when the service does not say
 * @param answer   for what it writes; NaN when the service does not say
 */
public record ModelPrice(double question, double answer) {
    /** The service does not say what it charges. */
    public static final ModelPrice UNKNOWN = new ModelPrice(Double.NaN, Double.NaN);
    /** A model on this computer or one that is given away. */
    public static final ModelPrice FREE = new ModelPrice(0, 0);
    /** One call of a model without a price is counted like this, rather too much than too little. */
    public static final double GUESS_PER_CALL = 0.05;

    public boolean known() {
        return !Double.isNaN(question) && !Double.isNaN(answer);
    }

    public boolean free() {
        return question == 0 && answer == 0;
    }

    /** US dollars for one call with so many tokens. */
    public double dollars(long questionTokens, long answerTokens) {
        return known() ? (questionTokens * question + answerTokens * answer) / 1_000_000 : GUESS_PER_CALL;
    }
}
