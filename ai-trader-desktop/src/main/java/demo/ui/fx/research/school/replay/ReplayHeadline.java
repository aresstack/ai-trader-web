package demo.ui.fx.research.school.replay;

import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/** What a case ends with, the verdict and the figure: below each other, or side by side where the row is long enough. */
final class ReplayHeadline extends Region {
    /** From this width on both stand in one row. */
    private static final double ROW = 340, GAP = 12, CLOSE = 6;

    private Label verdict = new Label();
    private HBox outcome = new HBox();

    ReplayHeadline() {
        setMinWidth(0);
    }

    void show(Label verdict, HBox outcome) {
        this.verdict = verdict;
        this.outcome = outcome;
        getChildren().setAll(verdict, outcome);
    }

    private double words(double width) {
        return width < ROW ? width : Math.max(120, width - outcome.prefWidth(-1) - GAP);
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefWidth(double height) {
        return 240;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        double wide = width < 0 ? 240 : width, said = verdict.prefHeight(words(wide)), figure = outcome.prefHeight(-1);
        return Math.ceil(wide < ROW ? said + CLOSE + figure : Math.max(said, figure));
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), words = words(width), said = Math.ceil(verdict.prefHeight(words)), figure = Math.ceil(outcome.prefHeight(-1));
        if (width < ROW) {
            verdict.resizeRelocate(0, 0, words, said);
            outcome.resizeRelocate(0, said + CLOSE, width, figure);
        } else {
            double high = Math.max(said, figure), wide = Math.ceil(outcome.prefWidth(-1));
            verdict.resizeRelocate(0, snapPositionY((high - said) / 2), words, said);
            outcome.resizeRelocate(snapPositionX(width - wide), snapPositionY((high - figure) / 2), wide, figure);
        }
    }
}
