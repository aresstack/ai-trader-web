package com.aresstack.aitrader.application.workspace;

import java.util.Locale;
import java.util.Optional;

/**
 * Every view the workspace can show. A panel of any kind may sit in one of the four tool slots
 * or as a free window in the central area; the kind only decides defaults and whether several
 * instances make sense.
 */
public enum PanelKind {
    CHART("Chart", true),
    QUOTE("Kurse", false),
    NEWS("Nachrichten", false),
    PORTFOLIO("Depot", false),
    WATCHLIST("Watchlist", false),
    SEARCH("Suche", false),
    ORDER("Order", false),
    ASSISTANT("KI-Assistent", false),
    ORDERS("Orders", false),
    PERFORMANCE("Entwicklung", false);

    private final String label;
    private final boolean multiInstance;

    PanelKind(String label, boolean multiInstance) {
        this.label = label;
        this.multiInstance = multiInstance;
    }

    public String label() {
        return label;
    }

    /** Charts of different instruments coexist; everything else opens once and is focused again. */
    public boolean multiInstance() {
        return multiInstance;
    }

    /** Stable lower-case identifier used by commands and stored files, e.g. {@code "order"}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<PanelKind> parse(String text) {
        if (text == null) return Optional.empty();
        for (PanelKind kind : values()) {
            if (kind.name().equalsIgnoreCase(text)) return Optional.of(kind);
        }
        return Optional.empty();
    }
}
