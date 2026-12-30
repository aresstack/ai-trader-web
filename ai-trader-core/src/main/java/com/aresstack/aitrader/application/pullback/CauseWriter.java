package com.aresstack.aitrader.application.pullback;

/**
 * A language model that may put a found reason into words. It is optional: without it the most
 * important headline stands there as it was published.
 */
public interface CauseWriter {
    /** Whether a model can be asked right now and the user wants it to be. */
    boolean ready();

    /**
     * One question, one answer. Blocking.
     *
     * @param role     what the model is to do, and what it must not do
     * @param question the reports to choose from
     * @throws RuntimeException when the model does not answer
     */
    String answer(String role, String question);

    static CauseWriter none() {
        return new CauseWriter() {
            @Override public boolean ready() {
                return false;
            }

            @Override public String answer(String role, String question) {
                throw new IllegalStateException("Kein Sprachmodell gewählt.");
            }
        };
    }
}
