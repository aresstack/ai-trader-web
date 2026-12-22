package com.aresstack.aitrader.domain.news;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One headline of an additional news source, kept as the source listed it.
 *
 * @param provider     id of the source that listed the item, e.g. {@code "finviz"}
 * @param title        original title, unchanged
 * @param publisher    publishing house as the source names it; empty when not stated
 * @param language     ISO 639-1 code; empty when the source does not state or imply it
 * @param url          link to the article at the publisher
 * @param publishedAt  publication time; null when the source only gives a day or nothing
 * @param publishedDay publication day in the source's market time zone; null when unknown
 * @param firstSeen    when this application first observed the item
 */
public record ExternalNewsItem(String provider, NewsKind kind, String title, String publisher, String language,
                               String url, Instant publishedAt, LocalDate publishedDay, Instant firstSeen,
                               List<NewsLink> links) {
    public ExternalNewsItem {
        if (provider == null || provider.isBlank()) throw new IllegalArgumentException("Meldung ohne Quelle.");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("Meldung ohne Titel.");
        if (url == null || url.isBlank()) throw new IllegalArgumentException("Meldung ohne Link.");
        if (firstSeen == null) throw new IllegalArgumentException("Meldung ohne Beobachtungszeit.");
        kind = kind == null ? NewsKind.NEWS : kind;
        title = title.strip();
        publisher = publisher == null ? "" : publisher.strip();
        language = language == null ? "" : language.strip();
        url = url.strip();
        links = links == null ? List.of() : List.copyOf(links);
    }

    public ExternalNewsItem withFirstSeen(Instant value) {
        return new ExternalNewsItem(provider, kind, title, publisher, language, url, publishedAt, publishedDay, value, links);
    }

    public ExternalNewsItem withLinks(List<NewsLink> value) {
        return new ExternalNewsItem(provider, kind, title, publisher, language, url, publishedAt, publishedDay, firstSeen, value);
    }

    /** Address without tracking parameters; two items with the same value are the same article. */
    public String canonicalUrl() {
        return NewsUrls.canonical(url);
    }
}
