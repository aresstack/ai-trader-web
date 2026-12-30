package com.aresstack.aitrader.domain.ideas;

import java.util.List;
import java.util.Objects;

/**
 * A candidate that did not become an idea, or an idea of the last days that would be none today, with the reason. The user can read why something
 * obvious is missing.
 *
 * @param rule   which exclusion it was, for grouping, e.g. "Zahlen in zwei Tagen"
 * @param reason the reason with its figures, e.g. "Quartalszahlen am 31.12."
 * @param idea   id of the idea in the book; empty for a candidate that never was one
 */
public record RefusedIdea(IdeaSecurity security, String rule, String reason, List<String> sources, String idea) {
    public RefusedIdea {
        Objects.requireNonNull(security, "security");
        rule = rule == null ? "" : rule;
        reason = reason == null || reason.isBlank() ? rule : reason;
        sources = sources == null ? List.of() : List.copyOf(sources);
        idea = idea == null ? "" : idea;
    }

    public RefusedIdea(IdeaSecurity security, String rule, String reason, List<String> sources) {
        this(security, rule, reason, sources, "");
    }

    /** The same said about an idea that was written down before. */
    public RefusedIdea of(TradeIdea written) {
        return new RefusedIdea(security, rule, reason, sources, written.id());
    }
}
