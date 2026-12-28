package com.aresstack.aitrader.application.insight;

/**
 * The language model a synthesis may ask for its conclusion. It gets the stored findings as text and nothing
 * else, and what it answers is marked as a model's conclusion in the report.
 */
public interface InsightModel {
    /** Whether a model is set up; asked before a report promises a conclusion. */
    boolean available();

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
