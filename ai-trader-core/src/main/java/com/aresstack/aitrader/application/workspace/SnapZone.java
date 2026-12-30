package com.aresstack.aitrader.application.workspace;

/**
 * One zone of a snap layout, relative to the central area: fractions of its width and height.
 * UI independent; the desktop maps it onto pixels when a window is dropped into it.
 */
public record SnapZone(double x, double y, double width, double height) {
    public SnapZone {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Zone size must be positive.");
        x = Math.max(0, Math.min(1, x));
        y = Math.max(0, Math.min(1, y));
        width = Math.min(width, 1 - x);
        height = Math.min(height, 1 - y);
    }

    /** True when the relative point lies inside the zone. */
    public boolean contains(double relativeX, double relativeY) {
        return relativeX >= x && relativeX < x + width && relativeY >= y && relativeY < y + height;
    }

    /** Pixel bounds inside an area, with a small gap on every side so neighbours do not touch. */
    public PanelBounds bounds(double areaWidth, double areaHeight, double gap) {
        double left = x * areaWidth + gap;
        double top = y * areaHeight + gap;
        double w = Math.max(1, width * areaWidth - 2 * gap);
        double h = Math.max(1, height * areaHeight - 2 * gap);
        return new PanelBounds(left, top, w, h, areaWidth, areaHeight);
    }
}
