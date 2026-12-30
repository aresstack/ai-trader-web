package com.aresstack.aitrader.application.insight;

/**
 * The language model a hypothesis may be assessed by. It gets the stored findings as text and nothing else, and what it
 * answers is marked as a model's conclusion in the report. Every answer costs money, so whoever asks knows the price first.
 */
public interface InsightModel {
    /**
     * What an answer would cost.
     *
     * @param words    for a button, e.g. "höchstens 2 US-Cent"; may be empty
     * @param obstacle why nobody would be asked right now, a sentence for the user; empty when somebody would be
     */
    record Price(String words, String obstacle) {
        public boolean possible() {
            return obstacle.isEmpty();
        }
    }

    /** Whether a model is set up; asked before a report promises a conclusion. */
    boolean available();

    /** Asks nobody and costs nothing; may look up prices, so not on the UI thread. */
    default Price price(String brief, String material) {
        return new Price("", available() ? "" : "Es ist kein Sprachmodell eingerichtet.");
    }

    /**
     * @param brief    who the model is and what form the answer takes
     * @param material the findings to weigh
     * @return the answer; blocking
     * @throws RuntimeException with a message for the user when the model fails
     */
    String conclude(String brief, String material);

    static InsightModel none() {
        return new InsightModel() {
            @Override public boolean available() {
                return false;
            }

            @Override public String conclude(String brief, String material) {
                throw new IllegalStateException("Es ist kein Sprachmodell eingerichtet.");
            }
        };
    }
}
