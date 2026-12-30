package com.aresstack.aitrader.domain.research.sectors;

import java.util.Locale;
import java.util.Optional;

/** The eleven sectors every share is sorted into, the same ones for all markets. */
public enum Sector {
    TECHNOLOGY("Technologie"),
    COMMUNICATION("Kommunikation"),
    DISCRETIONARY("Zyklischer Konsum"),
    STAPLES("Basiskonsum"),
    HEALTH("Gesundheit"),
    FINANCIALS("Finanzen"),
    INDUSTRIALS("Industrie"),
    ENERGY("Energie"),
    MATERIALS("Grundstoffe"),
    UTILITIES("Versorger"),
    REAL_ESTATE("Immobilien");

    private final String label;

    Sector(String label) {
        this.label = label;
    }

    /** What people call it, e.g. "Zyklischer Konsum". */
    public String label() {
        return label;
    }

    /** By its label or its name, in any case. */
    public static Optional<Sector> of(String text) {
        if (text == null) return Optional.empty();
        String asked = text.strip().toLowerCase(Locale.GERMAN);
        for (Sector sector : values()) {
            if (sector.label.toLowerCase(Locale.GERMAN).equals(asked) || sector.name().toLowerCase(Locale.ROOT).equals(asked)) return Optional.of(sector);
        }
        return Optional.empty();
    }
}
