package com.aresstack.aitrader.domain.insight;

import java.util.Locale;
import java.util.Optional;

/** The stages of the report system: subject reports of the three pillars and the synthesis above them. */
public enum ReportKind {
    GEOPOLITICAL("Nachrichtenlage"),
    FUNDAMENTAL("Kennzahlen"),
    TECHNICAL("Kursbild"),
    /** The hypothesis weighed against its partial reports. */
    SYNTHESIS("Zusammenfassung"),
    /** What the named securities did since the hypothesis was worded, against what it expected. */
    REVIEW("Rückblick"),
    /** Written by an assistant outside the fixed methods, e.g. over MCP. */
    NOTE("Notiz");

    private final String label;

    ReportKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<ReportKind> parse(String text) {
        for (ReportKind kind : values()) {
            if (kind.name().equalsIgnoreCase(text) || kind.label.equalsIgnoreCase(text)) return Optional.of(kind);
        }
        return Optional.empty();
    }
}
