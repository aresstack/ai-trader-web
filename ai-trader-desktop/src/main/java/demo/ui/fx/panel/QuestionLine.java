package demo.ui.fx.panel;

import javafx.geometry.Orientation;
import javafx.scene.control.Labeled;
import javafx.scene.layout.Region;

/** Controls and what they lead to, to be read as one line; where that is too long, the text goes below the controls and wraps. */
final class QuestionLine extends Region {
    private static final double GAP = 8, LINE = 3;
    private final Region controls;
    private final Labeled text;

    QuestionLine(Region controls, Labeled text) {
        this.controls = controls;
        this.text = text;
        getChildren().addAll(controls, text);
    }

    private double room(double width) {
        return width - snappedLeftInset() - snappedRightInset();
    }

    private boolean beside(double width) {
        return controls.prefWidth(-1) + GAP + text.prefWidth(-1) <= room(width);
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset(), width = room(getWidth());
        double wide = Math.min(width, controls.prefWidth(-1)), high = controls.prefHeight(-1);
        controls.resizeRelocate(left, top, wide, high);
        if (beside(getWidth())) {
            double tall = Math.min(high, text.prefHeight(-1));
            text.resizeRelocate(snapPositionX(left + wide + GAP), snapPositionY(top + (high - tall) / 2), width - wide - GAP, tall);
        } else {
            text.resizeRelocate(left, top + high + LINE, width, text.prefHeight(width));
        }
    }

    @Override protected double computePrefHeight(double width) {
        double insets = snappedTopInset() + snappedBottomInset(), high = controls.prefHeight(-1);
        return width < 0 || beside(width) || text.getText().isEmpty() ? insets + high : insets + high + LINE + text.prefHeight(room(width));
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + controls.prefWidth(-1) + GAP + text.prefWidth(-1) + snappedRightInset();
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }
}
