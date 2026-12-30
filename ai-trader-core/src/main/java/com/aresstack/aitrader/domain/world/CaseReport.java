package com.aresstack.aitrader.domain.world;

import java.time.Instant;
import java.util.LinkedHashSet;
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

    /**
     * This report and the same one sent again, by another source or a second time by its own: it stays the report it was
     * when it first came, carried by all of them, and takes what it did not know itself.
     */
    public CaseReport joined(CaseReport again) {
        Set<String> carriers = new LinkedHashSet<>();
        for (String all : List.of(carriedBy, again.carriedBy)) for (String one : all.split(",")) if (!one.isBlank()) carriers.add(one.strip());
        Set<String> instruments = new LinkedHashSet<>(tags);
        instruments.addAll(again.tags);
        // An address belongs to its publisher.
        boolean address = url.isEmpty() && !again.url.isEmpty();
        return new CaseReport(id, time == null ? again.time : time, headline, address || source.isEmpty() ? again.source : source,
                address ? again.url : url, String.join(", ", carriers), List.copyOf(instruments), countries.isEmpty() ? again.countries : countries);
    }
}
