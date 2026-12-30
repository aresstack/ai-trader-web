package demo.ui.fx.research.pullback;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;

/**
 * The price with its time and how far it moved over every span: beside each other where there is room, so that both
 * are read in one go, else the price above and the spans below in one line of their own.
 */
final class HeadFigures extends Region {
    private static final double BETWEEN = 16, CLOSE = 8, BELOW = 3;

    private final Label price, when;
    private final FlowPane spans;

    HeadFigures(Label price, Label when, FlowPane spans) {
        this.price = price;
        this.when = when;
        this.spans = spans;
        getChildren().addAll(price, when, spans);
    }

    private double first() {
        return Math.ceil(Math.max(price.prefWidth(-1), when.prefWidth(-1)));
    }

    /** All spans in one line; a flow pane itself only tells where it would wrap. */
    private double line() {
        double width = 0;
        for (Node span : spans.getChildren()) width += (width > 0 ? spans.getHgap() : 0) + Math.ceil(span.prefWidth(-1));
        return width;
    }

    private boolean beside(double width) {
        return width <= 0 || width >= first() + BETWEEN + line();
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return first() + BETWEEN + line();
    }

    @Override protected double computePrefHeight(double width) {
        double figures = price.prefHeight(-1);
        if (beside(width)) return Math.max(figures + when.prefHeight(-1), spans.prefHeight(line()));
        return figures + BELOW + spans.prefHeight(width);
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), figures = price.prefHeight(-1), caption = when.prefHeight(-1);
        price.resizeRelocate(0, 0, price.prefWidth(-1), figures);
        if (beside(width)) {
            when.resizeRelocate(0, figures, when.prefWidth(-1), caption);
            double height = spans.prefHeight(line());
            spans.resizeRelocate(snapPositionX(first() + BETWEEN), snapPositionY(Math.max(0, getHeight() - height)), line(), height);
            return;
        }
        double base = price.getBaselineOffset() - when.getBaselineOffset();
        when.resizeRelocate(snapPositionX(price.prefWidth(-1) + CLOSE), snapPositionY(base > 0 ? base : figures - caption), Math.max(0, Math.min(when.prefWidth(-1), width - price.prefWidth(-1) - CLOSE)), caption);
        spans.resizeRelocate(0, snapPositionY(figures + BELOW), width, spans.prefHeight(width));
    }
}
