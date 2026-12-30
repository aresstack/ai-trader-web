package com.aresstack.aitrader.domain.news;

import java.time.Instant;

/**
 * Proof that one source carried an article.
 *
 * @param provider  id of the source, e.g. {@code "comdirect"} or {@code "finviz"}
 * @param itemId    id of the item at that source; for comdirect the id the article text is loaded with
 * @param publisher publishing house or agency as that source names it
 * @param url       link to the publisher; empty when the source gives none
 * @param time      time the source states; null when it only gives a day or nothing
 * @param teaser    what the source says about the article beyond its title; empty when it lists the title only
 */
public record NewsEvidence(String provider, String itemId, String publisher, String title, String url, Instant time,
                           NewsKind kind, String teaser) {
    public NewsEvidence {
        publisher = publisher == null ? "" : publisher;
        url = url == null ? "" : url;
        itemId = itemId == null ? "" : itemId;
        kind = kind == null ? NewsKind.NEWS : kind;
        teaser = teaser == null ? "" : teaser.strip();
    }

    /** From a source that lists titles only. */
    public NewsEvidence(String provider, String itemId, String publisher, String title, String url, Instant time, NewsKind kind) {
        this(provider, itemId, publisher, title, url, time, kind, "");
    }
}
