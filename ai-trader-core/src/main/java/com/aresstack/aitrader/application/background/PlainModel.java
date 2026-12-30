package com.aresstack.aitrader.application.background;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * A language model that is asked one plain question: it gets a role and the material, has no tools and no
 * conversation, and gives its whole answer at once. Only {@link BackgroundModel} calls it, everybody else goes
 * through that one, so that every cent is counted.
 */
public interface PlainModel {
    /**
     * Which model would answer and what it charges. May ask the service for its prices and KeePass for the key, so
     * not on the UI thread.
     *
     * @param thorough the larger model for thorough work instead of the fast one, where one is chosen
     */
    Offer offer(boolean thorough);

    /**
     * Blocks until the answer is complete.
     *
     * @throws com.aresstack.aitrader.application.advisors.AdvisorModelException with a message for the user
     */
    Reply ask(Question question, BooleanSupplier cancelled);

    /**
     * @param brief        who the model is and what form the answer takes
     * @param material     what it works on
     * @param answerTokens the answer ends here at the latest
     */
    record Question(String brief, String material, int answerTokens, boolean thorough) {
    }

    /**
     * @param questionTokens as the service counted them, or -1
     * @param answerTokens   as the service counted them, or -1
     * @param dollars        what the service charged, in US dollars; NaN when it does not say
     */
    record Reply(String text, int questionTokens, int answerTokens, double dollars) {
    }

    /**
     * @param model    the model's name as the service knows it; empty when nobody can be asked
     * @param obstacle why nobody can be asked, a sentence for the user; empty when somebody can
     */
    record Offer(String model, ModelPrice price, String obstacle) {
        public Offer {
            model = Objects.requireNonNullElse(model, "");
            price = price == null ? ModelPrice.UNKNOWN : price;
            obstacle = Objects.requireNonNullElse(obstacle, "");
        }

        public static Offer none(String obstacle) {
            return new Offer("", ModelPrice.UNKNOWN, obstacle);
        }

        public boolean possible() {
            return obstacle.isEmpty();
        }
    }

    /** Where no model can be set up, e.g. in a test. */
    static PlainModel none() {
        return new PlainModel() {
            @Override public Offer offer(boolean thorough) {
                return Offer.none("Es ist noch kein Sprachmodell eingerichtet.");
            }

            @Override public Reply ask(Question question, BooleanSupplier cancelled) {
                throw new com.aresstack.aitrader.application.advisors.AdvisorModelException("Es ist noch kein Sprachmodell eingerichtet.");
            }
        };
    }
}
