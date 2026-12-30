package demo.ui.fx.research.school.replay;

import javafx.geometry.VPos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * A few figures compared: a name, a thin bar from the common zero line, the figure. The user's own bar stands out,
 * the others are what it is measured against. The names tell them apart, so no legend is needed.
 */
final class ReplayBars extends Region {
    /** @param tip what the figure means, or empty */
    record Row(String name, double value, String text, boolean own, String tip) {
    }

    private static final double ROW = 21, BAR = 8, GAP = 10, LEAST = 1.5;

    private record Line(Label name, Region bar, Label figure, double value) {
    }

    private final Region zero = new Region();
    private final List<Line> lines = new ArrayList<>();

    ReplayBars() {
        getStyleClass().add("replay-bars");
        zero.getStyleClass().add("zero");
        setMinWidth(0);
    }

    ReplayBars(List<Row> rows) {
        this();
        show(rows);
    }

    void show(List<Row> rows) {
        lines.clear();
        getChildren().setAll(zero);
        for (Row row : rows) {
            Label name = new Label(row.name()), figure = new Label(row.text());
            Region bar = new Region();
            bar.getStyleClass().addAll("bar", row.own() ? "own" : "other", row.value() < 0 ? "below" : "above");
            name.getStyleClass().add(row.own() ? "own-name" : "caption");
            figure.getStyleClass().add("figure");
            if (row.own()) figure.getStyleClass().add("own-name");
            if (!row.tip().isEmpty()) {
                for (Label each : List.of(name, figure)) each.setTooltip(tip(row.tip()));
                Tooltip.install(bar, tip(row.tip()));
            }
            lines.add(new Line(name, bar, figure, row.value()));
            getChildren().addAll(name, bar, figure);
        }
        requestLayout();
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(320);
        return tip;
    }

    private double names() {
        return lines.stream().mapToDouble(line -> Math.ceil(line.name().prefWidth(-1))).max().orElse(0);
    }

    private double figures() {
        return lines.stream().mapToDouble(line -> Math.ceil(line.figure().prefWidth(-1))).max().orElse(0);
    }

    @Override protected double computePrefHeight(double width) {
        return lines.size() * ROW;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return names() + figures() + 2 * GAP + 90;
    }

    @Override protected void layoutChildren() {
        double names = names(), figures = figures(), left = names + GAP, right = Math.max(left + 1, getWidth() - figures - GAP);
        double lowest = Math.min(0, lines.stream().mapToDouble(Line::value).min().orElse(0));
        double highest = Math.max(0, lines.stream().mapToDouble(Line::value).max().orElse(0));
        double unit = highest > lowest ? (right - left) / (highest - lowest) : 0;
        double axis = snapPositionX(left - lowest * unit);
        zero.resizeRelocate(axis, 0, 1, getHeight());
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            double y = i * ROW;
            layoutInArea(line.name(), 0, y, names, ROW, 0, javafx.geometry.HPos.LEFT, VPos.CENTER);
            layoutInArea(line.figure(), getWidth() - figures, y, figures, ROW, 0, javafx.geometry.HPos.RIGHT, VPos.CENTER);
            double length = Math.max(LEAST, snapSizeX(Math.abs(line.value()) * unit));
            line.bar().resizeRelocate(line.value() < 0 ? axis - length : axis + 1, snapPositionY(y + (ROW - BAR) / 2), length, BAR);
        }
    }
}
