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
 */
public record NewsEvidence(String provider, String itemId, String publisher, String title, String url, Instant time,
                           NewsKind kind) {
    public NewsEvidence {
        publisher = publisher == null ? "" : publisher;
        url = url == null ? "" : url;
        itemId = itemId == null ? "" : itemId;
        kind = kind == null ? NewsKind.NEWS : kind;
    }
}
