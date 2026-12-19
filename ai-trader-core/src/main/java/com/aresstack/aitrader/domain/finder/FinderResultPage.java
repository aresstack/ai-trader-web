package com.aresstack.aitrader.domain.finder;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One page of finder hits as the provider returned it. Short-lived: it is shown, maybe paged
 * through, and discarded; it is never stored as history.
 *
 * @param columns   the provider's column labels in order
 * @param sortKeys  the provider's sort key per column label, for the columns it sorts by
 * @param summary   the provider's own description of the search, e.g. its criteria line and hit count
 * @param pageCount number of pages the provider reports or implies, 0 when unknown
 * @param totalHits total hits the provider reports (possibly rounded), null when it shows none
 * @param error     failure text; the hits are then empty
 */
public record FinderResultPage(FinderQuery query, List<String> columns, Map<String, String> sortKeys, String summary,
                               List<DerivativeHit> hits, int page, int pageCount, Integer totalHits, Instant collectedAt,
                               String source, String sourceUrl, String error) {
    public FinderResultPage {
        Objects.requireNonNull(query, "query");
        columns = columns == null ? List.of() : List.copyOf(columns);
        sortKeys = sortKeys == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(sortKeys));
        summary = summary == null ? "" : summary;
        hits = hits == null ? List.of() : List.copyOf(hits);
        page = Math.max(1, page);
        pageCount = Math.max(0, pageCount);
        collectedAt = collectedAt == null ? Instant.now() : collectedAt;
        source = source == null ? "" : source;
        sourceUrl = sourceUrl == null ? "" : sourceUrl;
    }

    public boolean failed() {
        return error != null && !error.isBlank();
    }

    public boolean hasNext() {
        return pageCount > 0 ? page < pageCount : !hits.isEmpty();
    }

    public boolean hasPrevious() {
        return page > 1;
    }
}
