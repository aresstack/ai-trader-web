package com.aresstack.aitrader.analysis.reference;

import java.util.EnumSet;
import java.util.Set;

/** Reference layers of the analysis mode that the user can switch on and off. */
public enum AnalysisLayer {
    /** The 50- and 200-day lines, the pair the market talks about (golden and death cross). */
    MOVING_AVERAGES("Gleitende Durchschnitte 50 und 200 Tage"),
    /** The 20-, 38- and 100-day lines. */
    EXTRA_AVERAGES("Weitere Durchschnitte 20, 38 und 100 Tage"),
    /** Support and resistance zones found from swing highs and lows. */
    ZONES("Unterstützungen und Widerstände"),
    /** 52-week high and low. */
    RANGE_52W("52-Wochen-Hoch und -Tief"),
    /** The highest price in the available history. */
    HISTORIC_HIGH("Höchstkurs der verfügbaren Historie"),
    /** The figure strip above the chart. */
    FIGURES("Kennzahlenzeile");

    private final String label;

    AnalysisLayer(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** What the analysis mode shows unless the user chose otherwise. */
    public static Set<AnalysisLayer> defaults() {
        return EnumSet.of(MOVING_AVERAGES, ZONES, RANGE_52W, FIGURES);
    }
}
