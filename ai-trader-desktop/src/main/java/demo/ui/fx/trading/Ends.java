package demo.ui.fx.trading;

import javafx.geometry.HPos;
import javafx.geometry.Orientation;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.layout.Region;

/**
 * Two groups at both ends of one line. Where there is no room for both, the second one goes below the first, so
 * nothing is cut off in a narrow window.
 */
final class Ends extends Region {
    private final Node first;
    private final Node second;
    private final double gap;
    private final double between;

    /**
     * @param gap     least distance between the two on one line
     * @param between distance between the lines when they stand below each other
     */
    Ends(double gap, double between, Node first, Node second) {
        this.first = first;
        this.second = second;
        this.gap = gap;
        this.between = between;
        getChildren().addAll(first, second);
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    /** Whether both stand on one line. */
    private boolean together(double width) {
        return !first.isManaged() || !second.isManaged() || width < 0 || Math.ceil(first.prefWidth(-1)) + gap + Math.ceil(second.prefWidth(-1)) <= width;
    }

    private static double wide(Node node, double most) {
        return !node.isManaged() ? 0 : most < 0 ? node.prefWidth(-1) : Math.min(most, Math.ceil(node.prefWidth(-1)));
    }

    private static double high(Node node, double width) {
        return node.isManaged() ? node.prefHeight(node.getContentBias() == null ? -1 : width) : 0;
    }

    @Override protected double computeMinWidth(double height) {
        return Math.max(first.isManaged() ? first.minWidth(-1) : 0, second.isManaged() ? second.minWidth(-1) : 0);
    }

    @Override protected double computePrefWidth(double height) {
        boolean both = first.isManaged() && second.isManaged();
        return Math.ceil(wide(first, -1)) + (both ? gap : 0) + Math.ceil(wide(second, -1));
    }

    @Override protected double computePrefHeight(double width) {
        double one = high(first, wide(first, width)), other = high(second, wide(second, width));
        return together(width) ? Math.max(one, other) : one + between + other;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), height = getHeight(), one = wide(first, width), other = wide(second, width);
        if (together(width)) {
            if (first.isManaged()) layoutInArea(first, 0, 0, one, height, 0, HPos.LEFT, VPos.CENTER);
            if (second.isManaged()) layoutInArea(second, snapPositionX(width - other), 0, other, height, 0, HPos.RIGHT, VPos.CENTER);
        } else {
            double top = high(first, one);
            layoutInArea(first, 0, 0, one, top, 0, HPos.LEFT, VPos.CENTER);
            layoutInArea(second, 0, snapPositionY(top + between), other, high(second, other), 0, HPos.LEFT, VPos.CENTER);
        }
    }
}
