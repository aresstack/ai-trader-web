package com.aresstack.aitrader.domain.world;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One report about an event in the world, kept with the event after its source has dropped it.
 *
 * @param id        the headline's id at its source
 * @param time      when it was published; null when the source names no time
 * @param source    publisher; empty when unknown
 * @param url       address at the publisher; empty when the source gives none, as the broker's headlines do
 * @param carriedBy the sources that carried it, e.g. "comdirect, Finnhub"
 * @param tags      ids of the instruments the provider linked it to
 * @param countries ISO codes of the countries it belongs to on the map
 */
public record CaseReport(String id, Instant time, String headline, String source, String url, String carriedBy,
                         List<String> tags, Set<String> countries) {
    public CaseReport {
        Objects.requireNonNull(id, "id");
        headline = headline == null ? "" : headline.strip();
        source = source == null ? "" : source.strip();
        url = url == null ? "" : url.strip();
        carriedBy = carriedBy == null ? "" : carriedBy.strip();
        tags = tags == null ? List.of() : List.copyOf(tags);
        countries = countries == null ? Set.of() : Set.copyOf(countries);
    }

    /** Publisher, or the source that carried it when the publisher is unknown. */
    public String origin() {
        return source.isEmpty() ? carriedBy : source;
    }

    /** How many sources carried it, at least one. */
    public int carriers() {
        return carriedBy.isEmpty() ? 1 : carriedBy.split(",").length;
    }
}
