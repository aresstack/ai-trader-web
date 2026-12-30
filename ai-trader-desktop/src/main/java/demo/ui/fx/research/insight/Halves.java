package demo.ui.fx.research.insight;

import javafx.geometry.Orientation;
import javafx.scene.layout.Region;

/** Two cards of the same width beside each other and equally high, or one below the other where the room is narrow. */
final class Halves extends Region {
    private static final double BESIDE = 620;
    private final Region left, right;
    private final double gap;

    Halves(Region left, Region right, double gap) {
        this.left = left;
        this.right = right;
        this.gap = gap;
        setMinWidth(0);
        getChildren().addAll(left, right);
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefWidth(double height) {
        return BESIDE;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        double room = width < 0 ? (getWidth() > 0 ? getWidth() : BESIDE) : width;
        if (room < BESIDE) return left.prefHeight(room) + gap + right.prefHeight(room);
        double half = half(room);
        return Math.max(left.prefHeight(half), right.prefHeight(half));
    }

    private double half(double room) {
        return Math.floor((room - gap) / 2);
    }

    @Override protected void layoutChildren() {
        double room = getWidth();
        if (room < BESIDE) {
            double first = left.prefHeight(room);
            left.resizeRelocate(0, 0, room, first);
            right.resizeRelocate(0, first + gap, room, right.prefHeight(room));
            return;
        }
        double half = half(room);
        left.resizeRelocate(0, 0, half, getHeight());
        right.resizeRelocate(room - half, 0, half, getHeight());
    }
}
