package demo.ui.fx.research.pullback;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;

/**
 * The name with its buttons, what the company does, the price with its time and how far it moved over every span. Where
 * there is room, the buttons stand beside the name and the spans beside the price, so that all of it is read in one go.
 * In a small tile the name keeps its line to itself and is never cut: the buttons go beside the price, the spans below it.
 */
final class HeadLayout extends Region {
    private static final double GAP = 6, BETWEEN = 16, CLOSE = 8, BELOW = 3;

    private final Label name, about, price, when;
    private final Region buttons;
    private final FlowPane spans;

    HeadLayout(Label name, Region buttons, Label about, Label price, Label when, FlowPane spans) {
        this.name = name;
        this.buttons = buttons;
        this.about = about;
        this.price = price;
        this.when = when;
        this.spans = spans;
        getChildren().addAll(name, buttons, about, price, when, spans);
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return Math.max(wide(name) + BETWEEN + wide(buttons), Math.max(wide(price), wide(when)) + BETWEEN + line());
    }

    @Override protected double computePrefHeight(double width) {
        return arrange(width <= 0 ? computePrefWidth(-1) : width, false);
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        arrange(getWidth(), true);
    }

    private static double wide(Region node) {
        return Math.ceil(node.prefWidth(-1));
    }

    /** All spans in one line; a flow pane itself only tells where it would wrap. */
    private double line() {
        double width = 0;
        for (Node span : spans.getChildren()) width += (width > 0 ? spans.getHgap() : 0) + Math.ceil(span.prefWidth(-1));
        return width;
    }

    /** Works out where everything stands in this width, puts it there if wanted, and returns the height. */
    private double arrange(double width, boolean place) {
        boolean beside = width >= wide(name) + BETWEEN + wide(buttons);
        double named = beside ? width - BETWEEN - wide(buttons) : width, pressed = buttons.prefHeight(-1);
        double top = name.prefHeight(named);
        put(name, 0, 0, named, top, place);
        if (beside) {
            put(buttons, width - wide(buttons), 0, wide(buttons), pressed, place);
            top = Math.max(top, pressed);
        }
        if (about.isManaged()) {
            double height = about.prefHeight(width);
            put(about, 0, top + GAP, width, height, place);
            top += GAP + height;
        }
        return figures(top + GAP, width, !beside, place);
    }

    /** @param pressing whether the buttons stand in the line of the price */
    private double figures(double top, double width, boolean pressing, boolean place) {
        double figure = price.prefHeight(-1), caption = when.prefHeight(-1), first = Math.max(wide(price), wide(when));
        if (!pressing && width >= first + BETWEEN + line()) {
            double height = Math.max(figure + caption, spans.prefHeight(line()));
            put(price, 0, top, wide(price), figure, place);
            put(when, 0, top + figure, wide(when), caption, place);
            put(spans, first + BETWEEN, top + height - spans.prefHeight(line()), line(), spans.prefHeight(line()), place);
            return top + height;
        }
        double line = pressing ? Math.max(figure, buttons.prefHeight(-1)) : figure, down = (line - figure) / 2;
        put(price, 0, top + down, wide(price), figure, place);
        if (pressing) put(buttons, Math.max(0, width - wide(buttons)), top + (line - buttons.prefHeight(-1)) / 2, wide(buttons), buttons.prefHeight(-1), place);
        // On the line of the price where its time fits there whole, else below it.
        if (width - (pressing ? wide(buttons) + BETWEEN : 0) >= wide(price) + CLOSE + wide(when)) {
            put(when, wide(price) + CLOSE, top + down + price.getBaselineOffset() - when.getBaselineOffset(), wide(when), caption, place);
            top += line;
        } else {
            put(when, 0, top + line, Math.min(width, wide(when)), caption, place);
            top += line + caption;
        }
        double height = spans.prefHeight(width);
        put(spans, 0, top + BELOW, width, height, place);
        return top + BELOW + height;
    }

    private void put(Region node, double x, double y, double width, double height, boolean place) {
        if (place) node.resizeRelocate(snapPositionX(x), snapPositionY(y), width, height);
    }
}
