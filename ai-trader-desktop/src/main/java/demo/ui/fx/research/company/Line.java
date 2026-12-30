package demo.ui.fx.research.company;

import demo.ui.fx.theme.ThemeManager;
import javafx.beans.binding.DoubleBinding;
import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.layout.Region;

import java.util.List;

/**
 * One line of a list, or its head: the cells stand where the plan of the list says. A cell without a column is not
 * shown. How high it is follows what the user chose for the rows of all tables.
 */
class Line extends Region {
    /** What one line of text needs; two of them need twice as much. */
    static final double LEAST = 21;

    private final ColumnPlan plan;
    private final DoubleBinding height;
    private List<Node> cells = List.of();

    Line(ColumnPlan plan, double height, Node... cells) {
        this.plan = plan;
        this.height = height(height, LEAST);
        getStyleClass().add("list-line");
        cells(List.of(cells));
    }

    /** The height chosen for the rows of tables, at least as high as asked; the line is laid out again when the choice changes. */
    final DoubleBinding height(double normal, double least) {
        DoubleBinding chosen = ThemeManager.get().row(normal, least);
        chosen.addListener((value, before, now) -> requestLayout());
        return chosen;
    }

    final void cells(List<? extends Node> next) {
        cells = List.copyOf(next);
        getChildren().setAll(cells);
    }

    final List<Node> cells() {
        return cells;
    }

    final ColumnPlan plan() {
        return plan;
    }

    @Override protected double computePrefHeight(double width) {
        return snappedTopInset() + height.get() + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset(), tall = getHeight() - top - snappedBottomInset();
        for (int i = 0; i < cells.size(); i++) {
            Node cell = cells.get(i);
            boolean shown = plan.shown(i);
            cell.setVisible(shown);
            if (shown) layoutInArea(cell, left + plan.x(i), top, plan.width(i), tall, 0, plan.right(i) ? HPos.RIGHT : HPos.LEFT, VPos.CENTER);
        }
    }
}
