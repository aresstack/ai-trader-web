package com.aresstack.aitrader.domain.ideas;

import java.util.Objects;

/**
 * One reason for an idea, or one objection to it.
 *
 * @param source which idea source found it, e.g. {@code pullback}
 * @param text   the reason as one plain sentence, figures included
 * @param basis  where the figures come from, e.g. "Tageskurse der Heimatbörse bis 29.12."; never empty
 * @param points what it is worth in the ranking, 0 to 40; an objection carries its deduction as a positive number
 * @param link   the web address of the message or report behind it; empty when there is none
 */
public record IdeaReason(String source, ReasonOrigin origin, String text, String basis, int points, String link) {
    public IdeaReason {
        source = source == null ? "" : source;
        Objects.requireNonNull(origin, "origin");
        if (text == null || text.isBlank()) throw new IllegalArgumentException("A reason needs a text.");
        if (basis == null || basis.isBlank()) throw new IllegalArgumentException("A reason needs the source of its figures.");
        text = text.strip();
        basis = basis.strip();
        points = Math.max(0, points);
        link = link == null ? "" : link.strip();
    }

    public IdeaReason(String source, ReasonOrigin origin, String text, String basis, int points) {
        this(source, origin, text, basis, points, "");
    }

    public IdeaReason worth(int newPoints) {
        return new IdeaReason(source, origin, text, basis, newPoints, link);
    }
}
