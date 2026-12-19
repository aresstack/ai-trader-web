package com.aresstack.aitrader.analysis.drawing;

import java.util.List;

/**
 * Screen-space primitive that a {@link DrawingTool} produces for one rendering pass.
 *
 * <p>Renderers and the hit test only know these shapes, so a new tool needs no renderer change.
 * Coordinates are pixels of the plot; the stroke comes from the drawing's {@link DrawingStyle}.
 */
public sealed interface DrawingShape {
    /** A pixel position. */
    record Point(double x, double y) {
    }

    /** A straight segment; {@code guide} lines are drawn thinner and dashed, e.g. a channel's middle. */
    record Line(double x1, double y1, double x2, double y2, boolean guide) implements DrawingShape {
        public Line(double x1, double y1, double x2, double y2) {
            this(x1, y1, x2, y2, false);
        }
    }

    /** Connected segments; closed polylines may be filled translucently. */
    record Polyline(List<Point> points, boolean closed, boolean filled) implements DrawingShape {
        public Polyline {
            points = List.copyOf(points);
        }
    }

    /** Axis-aligned rectangle; filled rectangles get a translucent fill in the stroke colour. */
    record Rectangle(double x, double y, double width, double height, boolean filled) implements DrawingShape {
    }

    /** Axis-aligned ellipse around a centre. */
    record Ellipse(double centerX, double centerY, double radiusX, double radiusY, boolean filled) implements DrawingShape {
    }

    /** A filled area without outline, e.g. the inside of a trend channel. */
    record Area(List<Point> points) implements DrawingShape {
        public Area {
            points = List.copyOf(points);
        }
    }

    /** A label; {@code x}/{@code y} is its left baseline point. */
    record Text(double x, double y, String text) implements DrawingShape {
    }
}
