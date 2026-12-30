package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * Short facts with their names, e.g. "Hoch 101,20": as many beside each other as the window has room for, aligned like a
 * table. A window gets wider or narrower, the facts move; none is cut. In a column too narrow for the common line the
 * values stand at its right edge.
 */
public final class Facts extends Region {
    private static final double GAP = 18, INNER = 8, ROW = 20;
    private final List<Label> names = new ArrayList<>();
    private final List<Label> values = new ArrayList<>();

    public Facts() {
        getStyleClass().add("facts");
    }

    /** A further fact; the returned label holds its value. The name explains itself through the glossary. */
    public Label add(String name) {
        Label caption = new Label(name), value = new Label("–");
        caption.getStyleClass().add("caption");
        value.getStyleClass().add("fact-value");
        Terms.explain(caption, name);
        names.add(caption);
        values.add(value);
        getChildren().addAll(caption, value);
        return value;
    }

    private double nameWidth() {
        return names.stream().mapToDouble(name -> Math.ceil(name.prefWidth(-1))).max().orElse(0);
    }

    private double valueWidth() {
        return values.stream().mapToDouble(value -> Math.ceil(value.prefWidth(-1))).max().orElse(0);
    }

    /** What the longest pair needs on a line of its own. */
    private double pairWidth() {
        double widest = 0;
        for (int k = 0; k < names.size(); k++) widest = Math.max(widest, Math.ceil(names.get(k).prefWidth(-1)) + INNER + Math.ceil(values.get(k).prefWidth(-1)));
        return widest;
    }

    private int across(double width) {
        double one = nameWidth() + INNER + valueWidth();
        return (int) Math.max(1, Math.min(names.size(), Math.floor((width + GAP) / (one + GAP))));
    }

    private int down(double width) {
        int across = across(width);
        return (names.size() + across - 1) / across;
    }

    @Override protected void layoutChildren() {
        double width = getWidth();
        int across = across(width), down = down(width);
        double name = nameWidth();
        if (width < name + INNER + valueWidth()) {
            for (int k = 0; k < names.size(); k++) {
                double own = Math.ceil(names.get(k).prefWidth(-1)), value = Math.min(Math.ceil(values.get(k).prefWidth(-1)), Math.max(0, width - own - INNER));
                place(names.get(k), 0, k * ROW, own);
                place(values.get(k), width - value, k * ROW, value);
            }
            return;
        }
        // A little more room than needed goes between the columns, but the pairs stay together.
        double step = Math.min((width + GAP) / across, name + INNER + valueWidth() + GAP * 3);
        for (int k = 0; k < names.size(); k++) {
            // Read from top to bottom, like a column of a table.
            double x = snapPositionX(k / down * step), y = k % down * ROW;
            place(names.get(k), x, y, name);
            place(values.get(k), x + name + INNER, y, Math.min(step - name - INNER, width - x - name - INNER));
        }
    }

    private void place(Node node, double x, double y, double width) {
        double height = node.prefHeight(-1);
        node.resizeRelocate(x, snapPositionY(y + (ROW - height) / 2), Math.max(0, width), height);
    }

    @Override public javafx.geometry.Orientation getContentBias() {
        return javafx.geometry.Orientation.HORIZONTAL;
    }

    @Override protected double computePrefWidth(double height) {
        double one = nameWidth() + INNER + valueWidth();
        return one * 2 + GAP;
    }

    @Override protected double computePrefHeight(double width) {
        return down(width < 0 ? computePrefWidth(-1) : width) * ROW;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMinWidth(double height) {
        return pairWidth();
    }
}
