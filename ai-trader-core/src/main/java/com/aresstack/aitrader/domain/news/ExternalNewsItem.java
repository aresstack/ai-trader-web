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
 * @param summary      what the source says about the article beyond its title: a short excerpt, the tone it
 *                     measured; empty when the source lists the title only
 */
public record ExternalNewsItem(String provider, NewsKind kind, String title, String publisher, String language,
                               String url, Instant publishedAt, LocalDate publishedDay, Instant firstSeen,
                               List<NewsLink> links, String summary) {
    /** An item of a source that lists titles only. */
    public ExternalNewsItem(String provider, NewsKind kind, String title, String publisher, String language,
                            String url, Instant publishedAt, LocalDate publishedDay, Instant firstSeen,
                            List<NewsLink> links) {
        this(provider, kind, title, publisher, language, url, publishedAt, publishedDay, firstSeen, links, "");
    }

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
        summary = summary == null ? "" : summary.strip();
    }

    public ExternalNewsItem withFirstSeen(Instant value) {
        return new ExternalNewsItem(provider, kind, title, publisher, language, url, publishedAt, publishedDay, value, links, summary);
    }

    public ExternalNewsItem withLinks(List<NewsLink> value) {
        return new ExternalNewsItem(provider, kind, title, publisher, language, url, publishedAt, publishedDay, firstSeen, value, summary);
    }

    public ExternalNewsItem withProvider(String value) {
        return new ExternalNewsItem(value, kind, title, publisher, language, url, publishedAt, publishedDay, firstSeen, links, summary);
    }

    /** Address without tracking parameters; two items with the same value are the same article. */
    public String canonicalUrl() {
        return NewsUrls.canonical(url);
    }
}
