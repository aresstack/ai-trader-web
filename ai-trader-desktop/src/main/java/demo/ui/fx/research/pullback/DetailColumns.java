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
    /** Share of the width for the side with the picture. */
    private static final double PICTURE = 0.55;
    /** The most a part grows beyond its own height. */
    private static final double MOST_GROWTH = 260;

    private record Part(Node node, boolean right) {
    }

    private final List<Part> parts = new ArrayList<>();
    private Node growing;

    /** In one column the parts stand in the order they are added in; in two each of them has its side. */
    DetailColumns left(Node node) {
        return add(node, false);
    }

    DetailColumns right(Node node) {
        return add(node, true);
    }

    /** This part takes the height that is left, e.g. a chart in a high window. */
    DetailColumns grows(Node node) {
        growing = node;
        return this;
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
        double height = wide(room) ? Math.max(height(false, first(room)), height(true, second(room))) : height(null, room);
        return snappedTopInset() + height + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    private static double first(double width) {
        return Math.floor((width - BETWEEN) * PICTURE);
    }

    private static double second(double width) {
        return width - BETWEEN - first(width);
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset(), room = inner(getWidth()), height = getHeight() - top - snappedBottomInset();
        if (wide(room)) {
            place(false, left, top, first(room), height);
            place(true, left + first(room) + BETWEEN, top, second(room), height);
        } else {
            place(null, left, top, room, height);
        }
    }

    private List<Node> shown(Boolean right) {
        return parts.stream().filter(part -> part.node().isManaged() && (right == null || right == part.right())).map(Part::node).toList();
    }

    /** @param right the side, null for all parts */
    private double height(Boolean right, double width) {
        List<Node> nodes = shown(right);
        double height = Math.max(0, nodes.size() - 1) * GAP;
        for (Node node : nodes) height += snapSizeY(node.prefHeight(width));
        return height;
    }

    private void place(Boolean right, double x, double y, double width, double room) {
        double spare = Math.max(0, Math.min(MOST_GROWTH, room - height(right, width)));
        for (Node node : shown(right)) {
            double own = snapSizeY(node.prefHeight(width)) + (node == growing ? Math.floor(spare) : 0);
            node.resizeRelocate(snapPositionX(x), snapPositionY(y), width, own);
            y += own + GAP;
        }
    }
}
