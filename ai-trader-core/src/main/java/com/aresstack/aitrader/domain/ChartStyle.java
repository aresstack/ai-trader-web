package com.aresstack.aitrader.domain;

/** Price series renderers offered by the original AiTrader chart. */
public enum ChartStyle {
    CANDLESTICK("Kerzen"),
    BAR("OHLC-Balken"),
    LINE("Linie"),
    STEP("Stufen"),
    MOUNTAIN("Fläche"),
    DOT("Punkte");

    private final String label;

    ChartStyle(String label) {
        this.label = label;
    }

    @Override public String toString() {
        return label;
    }
}
