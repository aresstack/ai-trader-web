package com.aresstack.aitrader.domain.ideas;

import java.util.List;
import java.util.Objects;

/**
 * A candidate that did not become an idea, with the reason. The user can read why something obvious is missing.
 *
 * @param rule   which exclusion it was, for grouping, e.g. "Zahlen in zwei Tagen"
 * @param reason the reason with its figures, e.g. "Quartalszahlen am 31.12."
 */
public record RefusedIdea(IdeaSecurity security, String rule, String reason, List<String> sources) {
    public RefusedIdea {
        Objects.requireNonNull(security, "security");
        rule = rule == null ? "" : rule;
        reason = reason == null || reason.isBlank() ? rule : reason;
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}
