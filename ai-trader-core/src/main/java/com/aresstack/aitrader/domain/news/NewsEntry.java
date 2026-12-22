package com.aresstack.aitrader.domain.news;

import com.aresstack.aitrader.domain.NewsHeadline;

import java.time.Instant;
import java.util.List;

/**
 * One article in the combined news list with every source that carried it.
 *
 * @param headline  row for the news table; its id is the comdirect id when comdirect carried the
 *                  article, otherwise an id derived from the article address
 * @param evidence  one proof per source and listing, comdirect first
 * @param similar   reports of other publishers about the same story, bundled under this entry;
 *                  each keeps its own sources and stays retrievable
 * @param links     companies, sectors or market the sources relate the article to
 * @param language  ISO 639-1 code, empty when unknown
 * @param firstSeen first observation of the additional source's item; null for comdirect-only entries
 */
public record NewsEntry(NewsHeadline headline, List<NewsEvidence> evidence, List<NewsEntry> similar, NewsKind kind,
                        NewsExclusivity exclusivity, List<NewsLink> links, String language, Instant firstSeen,
                        NewsTimePrecision precision) {
    public NewsEntry {
        evidence = List.copyOf(evidence);
        similar = similar == null ? List.of() : List.copyOf(similar);
        kind = kind == null ? NewsKind.NEWS : kind;
        links = links == null ? List.of() : List.copyOf(links);
        language = language == null ? "" : language;
        precision = precision == null ? NewsTimePrecision.EXACT : precision;
    }

    public String id() {
        return headline.id();
    }

    public boolean carriedBy(String provider) {
        return evidence.stream().anyMatch(item -> item.provider().equals(provider));
    }

    /** True when a link of the given scope exists, certain or not. */
    public boolean linked(NewsScope scope) {
        return links.stream().anyMatch(link -> link.scope() == scope);
    }

    /** True when the article is only related to its company through an unverified symbol. */
    public boolean uncertainLink() {
        return links.stream().anyMatch(link -> !link.certain());
    }

    /** First address at a publisher among the sources; empty when only comdirect carried the article. */
    public String url() {
        return evidence.stream().map(NewsEvidence::url).filter(url -> !url.isBlank()).findFirst().orElse("");
    }

    /** Same article with the result of the comparison and its bundled reports. */
    public NewsEntry with(NewsExclusivity value, List<NewsEntry> bundled) {
        return new NewsEntry(headline, evidence, bundled, kind, value, links, language, firstSeen, precision);
    }
}
