package demo.ui.fx.research.finder;

import javafx.geometry.HPos;
import javafx.geometry.Orientation;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * The parts of a sentence, one after the other in as many lines as they need. What is going on stands at the end of the
 * first line and takes its room from that line only, and always the same: the parts keep their places while a search runs.
 */
final class SentencePane extends Pane {
    private static final double GAP = 8, BETWEEN = 3;
    private final Region end;
    private final double kept;

    /** @param kept what is kept free for {@code end}, even while it needs less */
    SentencePane(Region end, double kept, List<Node> parts) {
        this.end = end;
        this.kept = kept;
        getChildren().addAll(parts);
        getChildren().add(end);
        setMinWidth(0);
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    private List<List<Node>> lines(double width) {
        List<List<Node>> lines = new ArrayList<>();
        lines.add(new ArrayList<>());
        double room = width - Math.max(kept, snapSizeX(end.prefWidth(-1))) - GAP, used = 0;
        for (Node part : getManagedChildren()) {
            if (part == end) continue;
            double wide = snapSizeX(part.prefWidth(-1));
            if (used > 0 && used + wide > room) {
                lines.add(new ArrayList<>());
                room = width;
                used = 0;
            }
            lines.getLast().add(part);
            used += wide + GAP;
        }
        return lines;
    }

    private double height(List<Node> line) {
        double high = 0;
        for (Node part : line) high = Math.max(high, snapSizeY(part.prefHeight(-1)));
        return high;
    }

    @Override protected double computePrefHeight(double width) {
        double inside = width < 0 ? Double.MAX_VALUE : width - snappedLeftInset() - snappedRightInset(), high = -BETWEEN;
        for (List<Node> line : lines(inside)) high += Math.max(height(line), high < 0 ? snapSizeY(end.prefHeight(-1)) : 0) + BETWEEN;
        return snappedTopInset() + high + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    /** It takes whatever room there is and asks for none. */
    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + snappedRightInset() + 1;
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), y = snappedTopInset(), width = getWidth() - left - snappedRightInset();
        boolean first = true;
        for (List<Node> line : lines(width)) {
            double high = Math.max(height(line), first ? snapSizeY(end.prefHeight(-1)) : 0), x = left;
            for (Node part : line) {
                double wide = Math.min(width, snapSizeX(part.prefWidth(-1)));
                layoutInArea(part, x, y, wide, high, 0, HPos.LEFT, VPos.CENTER);
                x += wide + GAP;
            }
            if (first) {
                double wide = snapSizeX(end.prefWidth(-1));
                layoutInArea(end, left + width - wide, y, wide, high, 0, HPos.RIGHT, VPos.CENTER);
            }
            first = false;
            y += high + BETWEEN;
        }
    }
}
