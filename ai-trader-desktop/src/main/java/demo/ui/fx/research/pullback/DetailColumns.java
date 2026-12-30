package demo.ui.fx.research.pullback;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * The parts of the detail one below the other, or in two columns where the window is wide enough. A part never
 * changes its parent for that, so a chart keeps its view and an open report stays open.
 */
final class DetailColumns extends Region {
    private static final double TWO = 720, BETWEEN = 26, GAP = 16;

    private record Part(Node node, boolean right) {
    }

    private final List<Part> parts = new ArrayList<>();

    /** In one column the parts stand in the order they are added in; in two each of them has its side. */
    DetailColumns left(Node node) {
        return add(node, false);
    }

    DetailColumns right(Node node) {
        return add(node, true);
    }

    private DetailColumns add(Node node, boolean right) {
        parts.add(new Part(node, right));
        getChildren().add(node);
        return this;
    }

    private static boolean wide(double width) {
        return width >= TWO;
    }

    private double inner(double width) {
        return Math.max(1, width - snappedLeftInset() - snappedRightInset());
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return 420;
    }

    @Override protected double computePrefHeight(double width) {
        double room = inner(width > 0 ? width : getWidth() > 0 ? getWidth() : 420);
        double height = wide(room) ? Math.max(place(false, 0, 0, half(room), false), place(true, 0, 0, half(room), false)) : place(null, 0, 0, room, false);
        return snappedTopInset() + height + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    private static double half(double width) {
        return Math.floor((width - BETWEEN) / 2);
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset(), room = inner(getWidth());
        if (wide(room)) {
            place(false, left, top, half(room), true);
            place(true, left + room - half(room), top, half(room), true);
        } else {
            place(null, left, top, room, true);
        }
    }

    /**
     * @param right the side to place, null for all parts
     * @return the height it takes
     */
    private double place(Boolean right, double x, double y, double width, boolean move) {
        double height = 0;
        for (Part part : parts) {
            if (!part.node().isManaged() || right != null && right != part.right()) continue;
            if (height > 0) height += GAP;
            double own = snapSizeY(part.node().prefHeight(width));
            if (move) part.node().resizeRelocate(snapPositionX(x), snapPositionY(y + height), width, own);
            height += own;
        }
        return height;
    }
}
