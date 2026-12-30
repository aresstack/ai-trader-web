package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.domain.pullback.PullbackPoint;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/** What speaks for an entry and what against it, taken from the data; side by side where there is room. */
final class PointsBox extends Region {
    private static final double SIDE_BY_SIDE = 420, GAP = 18, BETWEEN = 8;
    private final VBox pros = new VBox(3), contras = new VBox(3);
    private List<PullbackPoint> shown = List.of();

    PointsBox() {
        setId("pullback-points");
        getChildren().addAll(pros, contras);
        setMinWidth(0);
    }

    void show(List<PullbackPoint> points) {
        PullbackUi.show(this, !points.isEmpty());
        if (points.equals(shown)) return;
        shown = List.copyOf(points);
        fill(pros, "Dafür", Icons.PLUS, points.stream().filter(PullbackPoint::speaksFor).toList(), "Nichts Belegbares gefunden");
        fill(contras, "Dagegen", Icons.MINIMIZE, points.stream().filter(point -> !point.speaksFor()).toList(), "Nichts Belegbares gefunden");
        requestLayout();
    }

    private static void fill(VBox box, String title, String icon, List<PullbackPoint> points, String nothing) {
        List<Node> lines = new java.util.ArrayList<>();
        lines.add(PullbackUi.title(title));
        for (PullbackPoint point : points) {
            Label text = PullbackUi.wrapped(point.text(), point.weight() >= 3 ? "strong" : "plain");
            HBox.setHgrow(text, Priority.ALWAYS);
            HBox line = new HBox(6, new HBox(Icons.of(icon, 10)), text);
            line.getStyleClass().add("point");
            line.setAlignment(Pos.TOP_LEFT);
            lines.add(PullbackUi.tip(line, point.basis().isEmpty() ? "" : "Quelle: " + point.basis()));
        }
        if (points.isEmpty()) lines.add(PullbackUi.wrapped(nothing, "caption"));
        box.getChildren().setAll(lines);
    }

    @Override public javafx.geometry.Orientation getContentBias() {
        return javafx.geometry.Orientation.HORIZONTAL;
    }

    private static double half(double width) {
        return Math.floor((width - GAP) / 2);
    }

    @Override protected double computePrefHeight(double width) {
        double room = width > 0 ? width : getWidth() > 0 ? getWidth() : SIDE_BY_SIDE;
        return room >= SIDE_BY_SIDE ? Math.max(pros.prefHeight(half(room)), contras.prefHeight(half(room))) : pros.prefHeight(room) + BETWEEN + contras.prefHeight(room);
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return SIDE_BY_SIDE;
    }

    @Override protected void layoutChildren() {
        double width = getWidth();
        if (width >= SIDE_BY_SIDE) {
            double half = half(width);
            pros.resizeRelocate(0, 0, half, pros.prefHeight(half));
            contras.resizeRelocate(width - half, 0, half, contras.prefHeight(half));
        } else {
            double above = pros.prefHeight(width);
            pros.resizeRelocate(0, 0, width, above);
            contras.resizeRelocate(0, above + BETWEEN, width, contras.prefHeight(width));
        }
    }
}
