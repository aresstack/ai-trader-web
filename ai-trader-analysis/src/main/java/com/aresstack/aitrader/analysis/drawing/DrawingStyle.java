package com.aresstack.aitrader.analysis.drawing;

import java.util.Objects;

/**
 * Stroke of a drawing.
 *
 * @param colour web colour such as {@code #3574f0}; empty means the chart's theme colour
 * @param width  stroke width in pixels, 0.5 to 8
 * @param dash   stroke pattern
 */
public record DrawingStyle(String colour, double width, LineDash dash) {
    public static final DrawingStyle DEFAULT = new DrawingStyle("", 1.5, LineDash.SOLID);

    public DrawingStyle {
        colour = colour == null ? "" : colour.trim();
        if (!colour.isEmpty() && !colour.matches("#[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("Colour must be #rrggbb: " + colour);
        }
        if (!Double.isFinite(width)) width = DEFAULT.width;
        width = Math.max(0.5, Math.min(8, width));
        dash = Objects.requireNonNullElse(dash, LineDash.SOLID);
    }

    public DrawingStyle withColour(String value) {
        return new DrawingStyle(value, width, dash);
    }

    public DrawingStyle withWidth(double value) {
        return new DrawingStyle(colour, value, dash);
    }

    public DrawingStyle withDash(LineDash value) {
        return new DrawingStyle(colour, width, value);
    }
}
