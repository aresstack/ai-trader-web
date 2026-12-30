package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of the analyst ratings of one security from one source. The provider's
 * own consensus is kept apart from the one AiTrader derives from the single ratings.
 *
 * @param providerConsensus the aggregation the provider published, null when it shows none
 * @param sections          what the houses say in words under the title {@link #REASONS}, and provider tables kept
 *                          verbatim that AiTrader could not interpret
 */
public record AnalystOpinions(String isin, String name, Instant collectedAt, String source, String sourceUrl,
                              DataAvailability availability, boolean authenticated, AnalystConsensus providerConsensus,
                              List<AnalystRating> ratings, List<InfoSection> sections, String error) {
    /** Title of the section with the reasons of single calls: one row per call with its day, the house and its words. */
    public static final String REASONS = "Begründungen";

    /** Without extra sections. */
    public AnalystOpinions(String isin, String name, Instant collectedAt, String source, String sourceUrl,
                           DataAvailability availability, boolean authenticated, AnalystConsensus providerConsensus,
                           List<AnalystRating> ratings, String error) {
        this(isin, name, collectedAt, source, sourceUrl, availability, authenticated, providerConsensus, ratings, List.of(), error);
    }

    public AnalystOpinions {
        Objects.requireNonNull(isin, "isin");
        name = name == null ? "" : name;
        Objects.requireNonNull(collectedAt, "collectedAt");
        source = source == null ? "" : source;
        sourceUrl = sourceUrl == null ? "" : sourceUrl;
        availability = availability == null ? DataAvailability.UNAVAILABLE : availability;
        ratings = ratings == null ? List.of() : List.copyOf(ratings);
        sections = sections == null ? List.of() : List.copyOf(sections);
        if (providerConsensus != null && providerConsensus.derived()) {
            throw new IllegalArgumentException("The provider consensus must not be a derived one.");
        }
    }

    public boolean available() {
        return availability == DataAvailability.AVAILABLE;
    }

    public Optional<AnalystConsensus> provider() {
        return Optional.ofNullable(providerConsensus);
    }

    /** AiTrader's own aggregation of the single ratings; empty without ratings. */
    public Optional<AnalystConsensus> derived() {
        return ratings.isEmpty() ? Optional.empty() : Optional.of(AnalystConsensus.derive(ratings));
    }
}
