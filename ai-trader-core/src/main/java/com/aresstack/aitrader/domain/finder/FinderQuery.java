package com.aresstack.aitrader.domain.finder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A search the user composed: finder, product type, field values keyed by the provider's
 * parameter names, the requested page and sort. Values are the provider's own (option values,
 * numbers as typed); the adapter does the encoding.
 *
 * @param page  one-based page of the result list
 * @param sort  the provider's sort key, empty for its default
 */
public record FinderQuery(FinderKind kind, String productType, Map<String, String> values, int page, String sort) {
    public FinderQuery {
        Objects.requireNonNull(kind, "kind");
        productType = productType == null ? "" : productType;
        values = values == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(values));
        page = Math.max(1, page);
        sort = sort == null ? "" : sort;
    }

    public FinderQuery withPage(int value) {
        return new FinderQuery(kind, productType, values, value, sort);
    }

    public FinderQuery withSort(String value) {
        return new FinderQuery(kind, productType, values, 1, value);
    }

    /** True when the user entered nothing but the defaults; a provider may refuse such a search. */
    public boolean blank() {
        return values.values().stream().allMatch(value -> value == null || value.isBlank());
    }
}
