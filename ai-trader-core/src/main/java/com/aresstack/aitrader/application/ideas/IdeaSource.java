package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.TrackRecord;

import java.util.List;
import java.util.Optional;

/**
 * One place ideas come from: a chart rule, reports of insiders, the world's news, an advisor's hypothesis. A new
 * source is added to the list the application hands to {@link TradeIdeas}; nothing else changes.
 *
 * <p>A run shows the securities to all sources one after the other, so that the prices of several hundred of
 * them are read once and need not be kept. A source proposes; whether a proposal becomes an idea is decided by
 * {@link IdeaSelection}, the same way for every source.
 */
public interface IdeaSource {
    /** When a source is asked. */
    enum Stage {
        /** Sees every security of the chosen markets; must not fetch anything per security. */
        WIDE,
        /** Sees only the few that stand out already; may take a moment for each. */
        NARROW
    }

    /** Stable id, stored with every idea; never renamed. */
    String id();

    /** What the user calls it, e.g. "Rücksetzer". */
    String name();

    /** What it looks for, in one or two sentences, for the tooltip and the advisors. */
    String description();

    default Stage stage() {
        return Stage.WIDE;
    }

    /** What its rule achieved on the stored prices, as measured in the last run; empty for a source that measures nothing itself. */
    default Optional<TrackRecord> record() {
        return Optional.empty();
    }

    /**
     * On how many cases its figures rested in the last run; 0 for a source that measures nothing. What was said on a fraction of them, in the first
     * hours of the program, has to prove itself again.
     */
    default long basis() {
        return record().map(TrackRecord::cases).orElse(0);
    }

    /** Begins one run. */
    Search begin(IdeaRun run);

    /** One run of one source. Used by one thread only. */
    interface Search {
        /** Called once per security, in any order. */
        default void look(IdeaStock stock) {
        }

        /** What was found, once all securities have been shown. */
        List<Candidate> finish();
    }
}
