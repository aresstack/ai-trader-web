package com.aresstack.aitrader.application.advisors;

import java.util.function.BooleanSupplier;

/**
 * Someone who does an advisor's thorough work in place of the large model, e.g. an assistant outside the
 * application. The advisor's fast model still leads the conversation and decides what to hand over.
 */
public interface AdvisorWorker {
    /** Whether this advisor's thorough work goes to this worker right now. */
    boolean takes(String advisorId);

    /**
     * Does the task and returns the result for the leading model to pass on.
     *
     * @param cancelled once true, the wait for the result ends
     * @throws AdvisorModelException with a message for the user when the worker does not answer
     */
    String work(AdvisorModel.Request request, String task, BooleanSupplier cancelled);
}
