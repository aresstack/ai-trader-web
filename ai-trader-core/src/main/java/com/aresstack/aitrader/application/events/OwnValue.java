package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSubject;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A company the user holds or watches, as its dates are looked for.
 *
 * @param name       name as the user sees it in the depot or the watchlist
 * @param keys       ISINs and ticker symbols of the company
 * @param relation   how it became an own value
 * @param via        the product or list behind it, e.g. "Optionsschein DEMO12" or "Merkliste Technologie"; may be empty
 * @param instrument the security to open; null when none is at hand
 */
public record OwnValue(String name, Set<String> keys, Relation relation, String via, Instrument instrument) {
    /** Strongest first. */
    public enum Relation {
        HELD("im Depot"), UNDERLYING("Basiswert einer Position"), WATCHED("auf der Merkliste");

        private final String label;

        Relation(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public OwnValue {
        Objects.requireNonNull(relation, "relation");
        name = name == null ? "" : name.strip();
        via = via == null ? "" : via.strip();
        keys = keys == null ? Set.of() : keys.stream().filter(key -> key != null && !key.isBlank())
                .map(key -> key.strip().toUpperCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    public boolean is(EventSubject subject) {
        return subject.company() && (keys.contains(subject.isin()) || keys.contains(subject.symbol()));
    }

    /** "im Depot", "Basiswert von Optionsschein DEMO12", "auf der Merkliste Technologie". */
    public String text() {
        if (via.isEmpty()) return relation.label();
        return relation == Relation.UNDERLYING ? "Basiswert von " + via : relation == Relation.WATCHED ? "auf der Merkliste „" + via + "“" : relation.label();
    }
}
