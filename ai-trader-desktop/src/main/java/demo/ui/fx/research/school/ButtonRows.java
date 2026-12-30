package demo.ui.fx.research.school;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/** Buttons beside each other, as many as fit. One that is longer than the page goes on in a second line instead of being cut. */
final class ButtonRows extends Region {
    private static final double GAP = 6;

    private record Placed(Node node, double x, double width, double height) {
    }

    ButtonRows(Node... buttons) {
        getChildren().addAll(buttons);
    }

    private List<List<Placed>> rows(double width) {
        List<List<Placed>> rows = new ArrayList<>();
        double x = 0;
        for (Node node : getManagedChildren()) {
            double wide = Math.min(width, snapSizeX(node.prefWidth(-1)));
            if (rows.isEmpty() || x + wide > width) {
                rows.add(new ArrayList<>());
                x = 0;
            }
            rows.getLast().add(new Placed(node, x, wide, snapSizeY(node.prefHeight(wide))));
            x += wide + GAP;
        }
        return rows;
    }

    private static double height(List<Placed> row) {
        return row.stream().mapToDouble(Placed::height).max().orElse(0);
    }

    @Override protected void layoutChildren() {
        Insets edge = getInsets();
        double y = edge.getTop();
        for (List<Placed> row : rows(getWidth() - edge.getLeft() - edge.getRight())) {
            double height = height(row);
            for (Placed each : row) {
                each.node().resizeRelocate(snapPositionX(edge.getLeft() + each.x()), snapPositionY(y + (height - each.height()) / 2), each.width(), each.height());
            }
            y += height + GAP;
        }
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefHeight(double width) {
        Insets edge = getInsets();
        List<List<Placed>> rows = rows(width < 0 ? Double.MAX_VALUE : width - edge.getLeft() - edge.getRight());
        return edge.getTop() + rows.stream().mapToDouble(ButtonRows::height).sum() + GAP * Math.max(0, rows.size() - 1) + edge.getBottom();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        Insets edge = getInsets();
        double width = getManagedChildren().stream().mapToDouble(node -> snapSizeX(node.prefWidth(-1)) + GAP).sum();
        return edge.getLeft() + Math.max(0, width - GAP) + edge.getRight();
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }
}
