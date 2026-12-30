package com.aresstack.aitrader.analysis.drawing;

import java.util.List;
import java.util.Optional;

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

    /** What a price means for a trade: each has the colour its line has everywhere in the program. */
    enum Role { ENTRY, STOP, TARGET }

    /** What may be won or lost: a quiet area in the colour of the price it reaches to, without an outline. */
    record Zone(double x, double y, double width, double height, Role role) implements DrawingShape {
    }

    /** One price of a trade between two times. */
    record Level(double x1, double x2, double y, Role role) implements DrawingShape {
    }

    /** A label; {@code x}/{@code y} is its left baseline point. */
    record Text(double x, double y, String text) implements DrawingShape {
    }

    /** The rectangle around some shapes: left, top, right, bottom; empty without a shape. */
    static Optional<double[]> around(List<DrawingShape> shapes) {
        double[] box = null;
        for (DrawingShape shape : shapes) {
            for (Point point : corners(shape)) {
                if (box == null) box = new double[] {point.x(), point.y(), point.x(), point.y()};
                box[0] = Math.min(box[0], point.x());
                box[1] = Math.min(box[1], point.y());
                box[2] = Math.max(box[2], point.x());
                box[3] = Math.max(box[3], point.y());
            }
        }
        return Optional.ofNullable(box);
    }

    private static List<Point> corners(DrawingShape shape) {
        return switch (shape) {
            case Line line -> List.of(new Point(line.x1(), line.y1()), new Point(line.x2(), line.y2()));
            case Polyline line -> line.points();
            case Area area -> area.points();
            case Rectangle box -> List.of(new Point(box.x(), box.y()), new Point(box.x() + box.width(), box.y() + box.height()));
            case Zone box -> List.of(new Point(box.x(), box.y()), new Point(box.x() + box.width(), box.y() + box.height()));
            case Ellipse round -> List.of(new Point(round.centerX() - round.radiusX(), round.centerY() - round.radiusY()),
                    new Point(round.centerX() + round.radiusX(), round.centerY() + round.radiusY()));
            case Level level -> List.of(new Point(level.x1(), level.y()), new Point(level.x2(), level.y()));
            case Text text -> List.of(new Point(text.x(), text.y() - 12), new Point(text.x() + 7 * text.text().length(), text.y() + 3));
        };
    }
}
