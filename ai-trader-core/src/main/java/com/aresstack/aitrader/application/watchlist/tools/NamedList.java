package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One of the lists there are, as an advisor speaks of it.
 *
 * @param list      its name and its values, as far as they are known
 * @param automatic what fills it; null for a list of the user and for one that follows an index
 * @param standard  whether the user has named it for every star of the program
 */
public record NamedList(Watchlist list, SmartList automatic, boolean standard) {
    public NamedList {
        Objects.requireNonNull(list, "list");
    }

    public static NamedList of(Watchlist list, boolean standard) {
        return new NamedList(list, null, standard);
    }

    public static NamedList of(SmartList list) {
        return new NamedList(new Watchlist(list.id(), list.name(), list.entries()), list, false);
    }

    String id() {
        return list.id();
    }

    String name() {
        return list.name();
    }

    String quoted() {
        return "„" + name() + "“";
    }

    /** Whether the user fills it, so that values can be put on it and taken off. */
    boolean own() {
        return automatic == null && list.index().isEmpty();
    }

    boolean holds(WatchlistEntry entry) {
        return !list.entriesOf(entry.listing().instrumentId(), entry.isin()).isEmpty();
    }

    /** "„Tech“ (8 Werte, Standardliste)". A list that fills itself does so only once somebody looks at it; until then nothing is said about how much is on it. */
    String brief(boolean front) {
        int count = list.entries().size();
        List<String> parts = new ArrayList<>();
        if (count > 0) parts.add(count == 1 ? "1 Wert" : count + " Werte");
        else if (automatic == null) parts.add("leer");
        if (standard) parts.add("Standardliste");
        if (front) parts.add("auf dem Bildschirm");
        return parts.isEmpty() ? quoted() : quoted() + " (" + String.join(", ", parts) + ")";
    }
}
