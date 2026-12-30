package com.aresstack.aitrader.domain.ideas;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One line of the idea book: the idea as it was written down, how it stands or ended, and whether the user put
 * it aside. An idea put aside is followed all the same, so the balance stays honest.
 *
 * @param dislike   why the user put it aside; {@code null} while it is shown
 * @param dislikedAt when that happened; {@code null} while it is shown
 */
public record IdeaEntry(TradeIdea idea, IdeaOutcome outcome, Dislike dislike, Instant dislikedAt) {
    public IdeaEntry {
        Objects.requireNonNull(idea, "idea");
        outcome = outcome == null ? IdeaOutcome.fresh(idea) : outcome;
        if ((dislike == null) != (dislikedAt == null)) throw new IllegalArgumentException("A dislike needs its time.");
    }

    public static IdeaEntry open(TradeIdea idea) {
        return new IdeaEntry(idea, null, null, null);
    }

    public IdeaEntry with(IdeaOutcome next) {
        return new IdeaEntry(idea, next, dislike, dislikedAt);
    }

    /** The same line with the idea as it reads today; for showing it, the book keeps what was written. */
    public IdeaEntry saying(TradeIdea today) {
        return new IdeaEntry(today, outcome, dislike, dislikedAt);
    }

    public IdeaEntry aside(Dislike reason, Instant at) {
        return new IdeaEntry(idea, outcome, reason, at);
    }

    public IdeaEntry shownAgain() {
        return new IdeaEntry(idea, outcome, null, null);
    }

    public boolean hidden() {
        return dislike != null;
    }

    public boolean open() {
        return !outcome.closed();
    }

    public Optional<Dislike> disliked() {
        return Optional.ofNullable(dislike);
    }
}
