package com.aresstack.aitrader.domain.news;

import java.time.Instant;
import java.util.List;

/**
 * Trial-run figures of the comparison between comdirect and an additional source.
 *
 * @param sources          one line per source
 * @param complete         false when the comdirect feed failed, delivered nothing or does not cover the
 *                         time of the additional items; nothing is then counted as additional
 * @param incompleteReason why the comparison is incomplete; empty when complete
 * @param windowStart      start of the time both sources cover; null without a common window
 * @param windowEnd        end of the time both sources cover; null without a common window
 */
public record NewsComparison(List<SourceLine> sources, boolean complete, String incompleteReason,
                             Instant windowStart, Instant windowEnd) {
    public NewsComparison {
        sources = List.copyOf(sources);
        incompleteReason = incompleteReason == null ? "" : incompleteReason;
    }

    /**
     * @param delivered  items the source delivered
     * @param duplicates delivered items that are the same article as another delivered item
     * @param additional articles only this source carried within the common window; 0 while the
     *                   comparison is incomplete
     * @param unverified articles only this source carried that could not be compared
     * @param failure    why the source delivered nothing or only its last valid state; empty when fine
     */
    public record SourceLine(String provider, String label, int delivered, int duplicates, int additional,
                             int unverified, String failure) {
        public SourceLine {
            failure = failure == null ? "" : failure;
        }

        public boolean failed() {
            return !failure.isBlank();
        }
    }

    public SourceLine source(String provider) {
        return sources.stream().filter(line -> line.provider().equals(provider)).findFirst().orElse(null);
    }

    /** One line per source for the status bar and the tooltip. */
    public String describe() {
        StringBuilder text = new StringBuilder();
        for (SourceLine line : sources) {
            if (!text.isEmpty()) text.append('\n');
            text.append(line.label()).append(": ").append(line.delivered()).append(" Meldungen, ")
                    .append(line.duplicates()).append(" Dubletten, ").append(line.additional()).append(" zusätzlich");
            if (line.unverified() > 0) text.append(", ").append(line.unverified()).append(" nicht abgleichbar");
            if (line.failed()) text.append(" – ").append(line.failure());
        }
        if (!complete) text.append("\nAbgleich unvollständig: ").append(incompleteReason);
        return text.toString();
    }
}
