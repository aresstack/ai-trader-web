package com.aresstack.aitrader.domain.ideas;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * What two advisors said when the user asked them to weigh something up, an idea or a position.
 *
 * @param pro    speaks for buying, or for keeping what is held
 * @param contra speaks against it
 */
public record IdeaDebate(Speech pro, Speech contra, Instant at) {
    public IdeaDebate {
        Objects.requireNonNull(pro, "pro");
        Objects.requireNonNull(contra, "contra");
        Objects.requireNonNull(at, "at");
    }

    /** @param advisor id of the advisor who speaks */
    public record Speech(String advisor, List<String> sentences) {
        public Speech {
            Objects.requireNonNull(advisor, "advisor");
            sentences = List.copyOf(sentences);
            if (sentences.isEmpty()) throw new IllegalArgumentException("A speech needs a sentence.");
        }

        public String text() {
            return String.join(" ", sentences);
        }
    }
}
