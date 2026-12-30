package com.aresstack.aitrader.application.daily;

/**
 * The language model that words a report: one question, one answer, no tools. What it would cost is known before
 * it is asked, because a report must never cost anything unnoticed. Whoever implements this keeps to the limit
 * the user has set and refuses a question that goes beyond it.
 */
public interface DailyModel {
    /**
     * Who would be asked right now.
     *
     * @param model   name of the model; empty when there is none
     * @param cents   what the question would cost, in US cents; 0 when it is free of charge, null when nobody names a price
     * @param missing why nobody can be asked, as a sentence for the user; empty when somebody can
     */
    record Offer(String model, Double cents, String missing) {
        public Offer {
            model = model == null ? "" : model.strip();
            missing = missing == null ? "" : missing.strip();
        }

        public boolean ready() {
            return missing.isEmpty();
        }

        public boolean free() {
            return cents != null && cents <= 0;
        }

        public static Offer none(String reason) {
            return new Offer("", null, reason);
        }
    }

    /**
     * @param cents what the question cost, in US cents
     * @param exact true when the provider named the amount, false when it is an estimate
     */
    record Answer(String text, String model, double cents, boolean exact) {
    }

    /** No answer, with a sentence for the user that says why. */
    class Unanswered extends RuntimeException {
        private final double cents;

        /** @param cents what the attempt cost all the same */
        public Unanswered(String message, double cents) {
            super(message);
            this.cents = cents;
        }

        public double cents() {
            return cents;
        }
    }

    /**
     * Who would be asked and what a question of this size would cost. May look up a price list, so it is called
     * from a worker thread.
     */
    Offer offer(long questionTokens, long answerTokens);

    /**
     * Asks once and waits for the answer.
     *
     * @param role     what to do, and what not to do
     * @param material the statements to use
     * @param tokens   the longest answer
     * @throws Unanswered when nothing came back or the user's limit has been reached
     */
    Answer write(String role, String material, int tokens);

    static DailyModel none() {
        return new DailyModel() {
            @Override public Offer offer(long questionTokens, long answerTokens) {
                return Offer.none("Es ist kein Sprachmodell eingerichtet.");
            }

            @Override public Answer write(String role, String material, int tokens) {
                throw new Unanswered("Es ist kein Sprachmodell eingerichtet.", 0);
            }
        };
    }
}
