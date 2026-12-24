package com.aresstack.aitrader.application.advisors;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The language model an advisor answers with. One call is one turn of the conversation: the model gets the
 * advisor's brief and what was said so far, and its answer arrives piece by piece, so it can be shown or spoken
 * while the rest is still being written.
 */
public interface AdvisorModel {
    /** One earlier line of the conversation. */
    record Turn(boolean user, String text) {
    }

    /**
     * What an answer is asked for.
     *
     * @param advisorId whose turn it is
     * @param brief     who the advisor is and how to speak
     * @param turns     the conversation so far, oldest first
     */
    record Request(String advisorId, String brief, List<Turn> turns) {
        public Request {
            turns = List.copyOf(turns);
        }
    }

    /**
     * Blocks until the answer is complete and returns all of it.
     *
     * @param onText    receives every piece of the answer in order, on the calling thread
     * @param cancelled asked between pieces; once true, the call ends with what has arrived
     * @throws AdvisorModelException with a message for the user when no model is set up or the model failed
     */
    String reply(Request request, Consumer<String> onText, BooleanSupplier cancelled);

    /** A model that is not set up: every call says so. */
    static AdvisorModel none() {
        return (request, onText, cancelled) -> {
            throw new AdvisorModelException("Es ist noch kein Sprachmodell eingerichtet.");
        };
    }
}
