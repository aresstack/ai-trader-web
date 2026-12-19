package com.aresstack.aitrader.domain;

import java.util.List;
import java.util.Objects;

/**
 * An index as listed by a provider's index overview.
 *
 * @param isin             index ISIN, the stable key
 * @param url              provider detail page the data was observed on
 * @param region           region label as reported, may be null
 * @param constituentCount member count as reported, null when the provider gave none
 * @param notationId       provider notation id (Comdirect {@code ID_NOTATION}), may be null
 * @param filters          overview filters (region, sector) under which the index appeared
 */
public record MarketIndex(String isin, String name, String url, String region, Integer constituentCount,
                          String notationId, List<IndexFilter> filters) {
    public MarketIndex {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(url, "url");
        filters = filters == null ? List.of() : List.copyOf(filters);
    }

    /** Overview filter the index was found under, e.g. region "Deutschland" or sector "Banken". */
    public record IndexFilter(String kind, String value, String label) {
        public IndexFilter {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(value, "value");
            label = label == null ? value : label;
        }
    }

    public List<String> sectors() {
        return filters.stream().filter(filter -> filter.kind().equals("sector")).map(IndexFilter::label).distinct().toList();
    }

    public List<String> regions() {
        return filters.stream().filter(filter -> filter.kind().equals("region")).map(IndexFilter::label).distinct().toList();
    }
}
