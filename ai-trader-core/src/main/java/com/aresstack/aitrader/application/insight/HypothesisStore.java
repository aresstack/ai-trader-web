package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.Hypothesis;

import java.util.List;
import java.util.Optional;

/** Where hypotheses are kept, each with all its earlier wordings. */
public interface HypothesisStore {
    /** Stores a new hypothesis (empty id) or the next version of an existing one and returns it numbered. */
    Hypothesis save(Hypothesis draft);

    /** The current wording of every hypothesis, the most recently changed first. */
    List<Hypothesis> all();

    Optional<Hypothesis> find(String id);

    /** All wordings of one hypothesis, newest first. */
    List<Hypothesis> wordings(String id);
}
