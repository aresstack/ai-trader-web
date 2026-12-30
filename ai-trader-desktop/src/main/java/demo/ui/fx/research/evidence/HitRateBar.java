package demo.ui.fx.research.evidence;

import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.List;

/**
 * The toolbar of the window "Trefferquoten". Its drop-downs never leave it, because each of them decides what the figures are
 * about: where they do not fit in one line, the first ones stand in a line of their own above the others.
 */
final class HitRateBar extends Region {
    private final HBox first;
    private final FitRow second;
    private final List<Region> kept;

    /**
     * @param first the drop-downs that go into a line of their own
     * @param second everything else, with what may leave or narrow
     * @param kept  what of the second part stays in any width
     */
    HitRateBar(List<? extends Node> first, FitRow second, List<Region> kept) {
        this.first = new HBox(Ui.GAP);
        this.first.getChildren().addAll(first);
        this.second = second;
        this.kept = kept;
        for (HBox part : List.of(this.first, second)) {
            part.getStyleClass().add("toolbar");
            part.setAlignment(Pos.CENTER_LEFT);
        }
        getChildren().addAll(this.first, second);
    }

    /** Whether everything that stays fits in one line. */
    boolean oneLine(double width) {
        double needed = first.prefWidth(-1) + second.snappedLeftInset() + second.snappedRightInset() - Ui.GAP;
        for (Region region : kept) needed += region.prefWidth(-1) + Ui.GAP;
        return needed <= width;
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return first.prefWidth(-1) + second.prefWidth(-1);
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        return oneLine(width < 0 ? getWidth() : width) ? Ui.TOOLBAR_HEIGHT : 2 * Ui.TOOLBAR_HEIGHT;
    }

    @Override protected double computeMaxHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        double width = getWidth();
        if (oneLine(width)) {
            // The two parts share one gap between them.
            double before = snapSizeX(first.prefWidth(-1)) - Ui.GAP;
            first.resizeRelocate(0, 0, before + Ui.GAP, Ui.TOOLBAR_HEIGHT);
            second.resizeRelocate(before, 0, Math.max(0, width - before), Ui.TOOLBAR_HEIGHT);
        } else {
            first.resizeRelocate(0, 0, width, Ui.TOOLBAR_HEIGHT);
            second.resizeRelocate(0, Ui.TOOLBAR_HEIGHT, width, Ui.TOOLBAR_HEIGHT);
        }
    }
}
