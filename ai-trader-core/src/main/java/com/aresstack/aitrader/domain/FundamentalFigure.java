package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One fundamental figure exactly as the provider states it: label, period, value, unit and
 * whether it is a historical, a current or an estimated figure. Nothing is converted; the unit
 * and currency are carried along so "Mio. EUR" stays distinguishable from "EUR".
 *
 * @param label    the provider's row label, e.g. "KGV" or "Umsatz"
 * @param period   the provider's column, e.g. "2024", "2026e" or "aktuell"
 * @param value    numeric value, null when the provider shows a placeholder such as "-"
 * @param unit     unit text as shown, e.g. "Mio. EUR", "%", "EUR" or empty
 * @param rawText  the cell text, kept so the UI can show exactly what the provider showed
 * @param origin   where exactly this figure comes from when the snapshot joins several sources, e.g.
 *                 "SEC EDGAR, 10-Q vom 09.12.2026, Quartal bis 25.10.2026"; empty means the snapshot's source
 */
public record FundamentalFigure(String label, String period, BigDecimal value, String unit, Kind kind, String rawText, String origin) {
    /** A figure of the snapshot's own source. */
    public FundamentalFigure(String label, String period, BigDecimal value, String unit, Kind kind, String rawText) {
        this(label, period, value, unit, kind, rawText, "");
    }

    /** Time reference of a figure; estimates are the provider's, never AiTrader's. */
    public enum Kind { HISTORICAL, CURRENT, ESTIMATE }

    public FundamentalFigure {
        Objects.requireNonNull(label, "label");
        period = period == null ? "" : period;
        unit = unit == null ? "" : unit;
        kind = kind == null ? Kind.CURRENT : kind;
        rawText = rawText == null ? (value == null ? "" : value.toPlainString()) : rawText;
        origin = origin == null ? "" : origin;
    }

    public boolean present() {
        return value != null;
    }

    /**
     * The value in base units for analytics: "Mio." and "Mrd." in the unit are multiplied out so
     * a row mixing both scales compares. The displayed figure stays as the provider showed it.
     */
    public BigDecimal baseValue() {
        if (value == null) return null;
        if (unit.contains("Mrd")) return value.movePointRight(9);
        if (unit.contains("Mio")) return value.movePointRight(6);
        if (unit.contains("Tsd")) return value.movePointRight(3);
        return value;
    }
}
