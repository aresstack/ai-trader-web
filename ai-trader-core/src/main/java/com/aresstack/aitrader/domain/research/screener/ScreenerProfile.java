package com.aresstack.aitrader.domain.research.screener;

import java.util.List;
import java.util.Objects;

/**
 * A stored screener: the provider's filters, its view and its sort order, each kept separately
 * so a profile is restored without any personal preset of the provider.
 *
 * @param id           stable local id
 * @param name         display name chosen by the user
 * @param provider     id of the screener provider that understands the codes, e.g. {@code finviz}
 * @param filters      provider filter codes; all of them apply together
 * @param view         provider code of the result view (decides the columns), may be empty
 * @param order        provider code of the sort order, may be empty
 * @param extraColumns provider columns the user chose to show next to the standard columns
 */
public record ScreenerProfile(String id, String name, String provider, List<String> filters, String view, String order,
                              List<String> extraColumns) {
    public ScreenerProfile {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id is required.");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Bitte einen Namen für das Profil angeben.");
        Objects.requireNonNull(provider, "provider");
        name = name.strip();
        filters = filters == null ? List.of() : filters.stream().map(String::strip).filter(code -> !code.isEmpty()).distinct().toList();
        view = view == null ? "" : view.strip();
        order = order == null ? "" : order.strip();
        extraColumns = extraColumns == null ? List.of() : List.copyOf(extraColumns);
    }

    public ScreenerProfile(String id, String name, String provider, List<String> filters, String view, String order) {
        this(id, name, provider, filters, view, order, List.of());
    }

    public ScreenerProfile rename(String value) {
        return new ScreenerProfile(id, value, provider, filters, view, order, extraColumns);
    }

    public ScreenerProfile withFilters(List<String> value) {
        return new ScreenerProfile(id, name, provider, value, view, order, extraColumns);
    }

    public ScreenerProfile withExtraColumns(List<String> value) {
        return new ScreenerProfile(id, name, provider, filters, view, order, value);
    }

    /** The same screener under a new id and name. */
    public ScreenerProfile copy(String newId, String newName) {
        return new ScreenerProfile(newId, newName, provider, filters, view, order, extraColumns);
    }

    @Override public String toString() {
        return name;
    }
}
