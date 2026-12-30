package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * One rule over daily prices, for rising prices. The same rule finds today's candidate and all its earlier signals,
 * so the hit rate shown with an idea is that of exactly the rule that found it.
 */
interface ChartRule {
    /** Stable id of the rule within its source; its measurement is kept under it. */
    String id();

    /** What the rule is about, as it stands in a sentence on its hit rate, e.g. "Rücksetzer im Aufwärtstrend". */
    String name();

    /** All signals of the rule, oldest first, at most one per day. */
    List<Signal> signals(Course course);

    /** Puts a signal of the newest days into words: reasons and objections with their figures. */
    void explain(Course course, Signal signal, IdeaSecurity security, Candidate.Builder idea, LocalDate today);

    /** What is about to become a signal; empty when nothing is. */
    default Optional<Candidate> waiting(Course course, IdeaSecurity security, LocalDate today) {
        return Optional.empty();
    }

    /** Whether the rule may carry an idea without a proven advantage, as long as other reasons support it. */
    default boolean standsAlone() {
        return true;
    }

    /** Whether the rule may at least support another reason while its advantage is not proven. */
    default boolean supportsUnproven() {
        return standsAlone();
    }
}
