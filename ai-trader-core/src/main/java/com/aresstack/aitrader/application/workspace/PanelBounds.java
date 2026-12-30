package com.aresstack.aitrader.application.workspace;

/**
 * Place and size of a panel window inside the central area, in pixels, together with the size of the
 * area they were measured in.
 *
 * <p>A measured place is a share of its area: {@link #in} tells where the window stands once the area
 * has another size, because the main window was resized, a side column was opened or the user sits at
 * another screen. The place itself stays as it was measured, so an area that shrinks and grows again
 * brings every window back to exactly where it was.
 *
 * @param areaWidth  width of the area the place belongs to; 0 when nobody recorded it, as in older files
 * @param areaHeight height of that area; 0 like the width
 */
public record PanelBounds(double x, double y, double width, double height, double areaWidth, double areaHeight) {
    public PanelBounds {
        if (!(width > 0) || !(height > 0)) throw new IllegalArgumentException("Panel size must be positive.");
        x = Math.max(0, x);
        y = Math.max(0, y);
        if (!(areaWidth > 0) || !(areaHeight > 0)) {
            areaWidth = 0;
            areaHeight = 0;
        }
    }

    /** Plain pixels of an unknown area; they keep their numbers in every area that has room for them. */
    public PanelBounds(double x, double y, double width, double height) {
        this(x, y, width, height, 0, 0);
    }

    /** A place given as shares of the area, each from 0 to 1. */
    public static PanelBounds share(double x, double y, double width, double height) {
        return new PanelBounds(x, y, width, height, 1, 1);
    }

    /** Whether the area the place was measured in is known. */
    public boolean measured() {
        return areaWidth > 0;
    }

    /** Whether the place is given as shares rather than pixels. */
    public boolean shared() {
        return areaWidth == 1 && areaHeight == 1;
    }

    public double right() {
        return x + width;
    }

    public double bottom() {
        return y + height;
    }

    /**
     * Where the window stands in an area of this size, on whole pixels. Edges are rounded, not sizes:
     * windows that touch keep touching, without a gap or an overlap of one pixel between them. A place
     * nobody measured keeps its pixels and only moves in where it would leave the area.
     */
    public PanelBounds in(double width, double height) {
        return in(width, height, 0);
    }

    /** As {@link #in(double, double)}, with a gap around windows whose place is given as shares. */
    public PanelBounds in(double width, double height, double gap) {
        if (!(width > 0) || !(height > 0)) return this;
        if (!measured()) {
            double w = Math.min(this.width, width);
            double h = Math.min(this.height, height);
            return new PanelBounds(Math.min(x, width - w), Math.min(y, height - h), w, h, width, height);
        }
        if (areaWidth == width && areaHeight == height) return this;
        // Shares leave room for the gap once around all windows and once between two of them.
        double inset = shared() ? Math.max(0, gap) : 0;
        double sx = (width - inset) / areaWidth, sy = (height - inset) / areaHeight;
        double left = Math.round(inset + x * sx), top = Math.round(inset + y * sy);
        // An area of 640.8 pixels, on a scaled screen, ends at 640.8 and not at the next whole pixel.
        double right = right() <= areaWidth ? Math.min(width, Math.round(inset + right() * sx)) : inset + right() * sx;
        double bottom = bottom() <= areaHeight ? Math.min(height, Math.round(inset + bottom() * sy)) : inset + bottom() * sy;
        return new PanelBounds(left, top, Math.max(1, right - inset - left), Math.max(1, bottom - inset - top), width, height);
    }

    /** Whether two places share more than an edge; both must be measured in the same area. */
    public boolean overlaps(PanelBounds other) {
        return Math.min(right(), other.right()) - Math.max(x, other.x) > 0.5
                && Math.min(bottom(), other.bottom()) - Math.max(y, other.y) > 0.5;
    }

    /** Whether a window here hides the other one completely. */
    public boolean covers(PanelBounds other) {
        return other.x > x - 1.5 && other.y > y - 1.5 && other.right() < right() + 1.5 && other.bottom() < bottom() + 1.5;
    }

    /** Whether both name the same place up to the rounding of a pixel. */
    public boolean near(PanelBounds other) {
        return other != null && Math.abs(x - other.x) < 1.5 && Math.abs(y - other.y) < 1.5
                && Math.abs(width - other.width) < 1.5 && Math.abs(height - other.height) < 1.5;
    }
}
