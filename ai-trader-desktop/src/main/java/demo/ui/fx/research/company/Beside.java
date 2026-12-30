package demo.ui.fx.research.company;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.layout.Region;

/** Two parts side by side where there is room for both, one below the other where there is not. A part without content leaves its place to the other. */
final class Beside extends Region {
    private final double from, share, gap;
    private final Region first, second;

    /**
     * @param from  width from which both stand side by side
     * @param share the first part's share of the width then
     */
    Beside(double from, double share, double gap, Region first, Region second) {
        this.from = from;
        this.share = share;
        this.gap = gap;
        this.first = first;
        this.second = second;
        getChildren().addAll(first, second);
    }

    private static boolean there(Node part) {
        return part.isManaged();
    }

    private boolean across(double width) {
        return width >= from && there(first) && there(second);
    }

    private double left(double width) {
        return Math.floor((width - gap) * share);
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefHeight(double width) {
        double wide = (width < 0 ? getWidth() : width) - snappedLeftInset() - snappedRightInset(), around = snappedTopInset() + snappedBottomInset();
        if (across(wide)) return around + snapSizeY(Math.max(first.prefHeight(left(wide)), second.prefHeight(wide - gap - left(wide))));
        double height = 0;
        if (there(first)) height += snapSizeY(first.prefHeight(wide));
        if (there(second)) height += snapSizeY(second.prefHeight(wide)) + (there(first) ? gap : 0);
        return around + height;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        double x = snappedLeftInset(), y = snappedTopInset(), wide = getWidth() - x - snappedRightInset(), tall = getHeight() - y - snappedBottomInset();
        if (across(wide)) {
            double left = left(wide);
            first.resizeRelocate(x, y, left, tall);
            second.resizeRelocate(x + left + gap, y, wide - left - gap, tall);
            return;
        }
        if (there(first)) {
            double height = snapSizeY(first.prefHeight(wide));
            first.resizeRelocate(x, y, wide, height);
            y += height + gap;
        }
        if (there(second)) second.resizeRelocate(x, y, wide, snapSizeY(second.prefHeight(wide)));
    }
}
