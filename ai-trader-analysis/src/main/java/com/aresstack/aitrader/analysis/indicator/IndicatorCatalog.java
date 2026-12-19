package com.aresstack.aitrader.analysis.indicator;

import java.util.List;
import java.util.Locale;

/** Searchable list of indicator types for pickers, assistants and screeners. */
public final class IndicatorCatalog {
    private IndicatorCatalog() {
    }

    public static List<IndicatorType> all() {
        return List.of(IndicatorType.values());
    }

    /** Case-insensitive match on short name, label, identifier or keywords; blank returns everything. */
    public static List<IndicatorType> search(String query) {
        String needle = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) return all();
        return all().stream().filter(type -> type.shortName().toLowerCase(Locale.ROOT).contains(needle)
                || type.label().toLowerCase(Locale.ROOT).contains(needle)
                || type.id().contains(needle)
                || type.keywords().toLowerCase(Locale.ROOT).contains(needle)).toList();
    }
}
