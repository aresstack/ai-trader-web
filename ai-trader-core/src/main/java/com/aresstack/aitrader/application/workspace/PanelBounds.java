package com.aresstack.aitrader.application.workspace;

/** Position and size of a panel window inside the central area, in pixels. */
public record PanelBounds(double x, double y, double width, double height) {
    public PanelBounds {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Panel size must be positive.");
        x = Math.max(0, x);
        y = Math.max(0, y);
    }
}
