package com.aresstack.aitrader.application.chart;

/** Which kinds of own trading activity the chart shows; each is switched separately. */
public record TradeLayers(boolean orders, boolean positions, boolean executions) {
    public static final TradeLayers ALL = new TradeLayers(true, true, true);
    public static final TradeLayers NONE = new TradeLayers(false, false, false);

    public boolean any() {
        return orders || positions || executions;
    }
}
