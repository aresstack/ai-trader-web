package demo.ui.fx.research.briefing;

import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where values lie on a scale: a band from the lowest to the highest, and marks with their names, e.g. today's
 * price in the range of the past year or next to what analysts expect. A mark may lie outside the band. Names
 * never overlap; they move apart as far as they have to.
 */
public final class SpanBar extends Region {
    private static final double BAND = 6, DOT = 5, TEXT = 15, GAP = 8;

    /**
     * @param above true when the name stands above the bar, false below
     * @param style style class of the mark, e.g. "price"
     */
    public record Mark(double value, String name, boolean above, String style) {
    }

    private final Region track = new Region();
    private final Region band = new Region();
    private final List<Circle> dots = new ArrayList<>();
    private final List<Label> names = new ArrayList<>();
    private List<Mark> marks = List.of();
    private double low, high;
    private boolean above;
    private boolean below;

    public SpanBar() {
        getStyleClass().add("span-bar");
        track.getStyleClass().add("track");
        band.getStyleClass().add("band");
    }

    public void show(double lowest, double highest, List<Mark> next) {
        if (lowest == low && highest == high && next.equals(marks)) return;
        low = lowest;
        high = highest;
        marks = List.copyOf(next);
        above = marks.stream().anyMatch(mark -> mark.above() && !mark.name().isEmpty());
        below = marks.stream().anyMatch(mark -> !mark.above() && !mark.name().isEmpty());
        dots.clear();
        names.clear();
        for (Mark mark : marks) {
            Circle dot = new Circle(DOT);
            dot.getStyleClass().addAll("mark", mark.style());
            dot.setManaged(false);
            // The ends of the band need no dot, only their numbers.
            dot.setVisible(!mark.style().equals("end"));
            Label name = new Label(mark.name());
            name.getStyleClass().addAll("mark-name", mark.style());
            name.setVisible(!mark.name().isEmpty());
            dots.add(dot);
            names.add(name);
        }
        getChildren().setAll(track, band);
        getChildren().addAll(dots);
        getChildren().addAll(names);
        requestLayout();
    }

    @Override protected void layoutChildren() {
        double width = getWidth();
        if (marks.isEmpty() || width <= 0) return;
        double from = Math.min(low, marks.stream().mapToDouble(Mark::value).min().orElse(low));
        double to = Math.max(high, marks.stream().mapToDouble(Mark::value).max().orElse(high));
        double span = to > from ? to - from : 1;
        double middle = snapPositionY((above ? TEXT + 3 : 0) + DOT + 1);
        double room = width - 2 * DOT;
        track.resizeRelocate(0, middle - 1, width, 2);
        double start = DOT + (low - from) / span * room, end = DOT + (high - from) / span * room;
        band.resizeRelocate(snapPositionX(start - BAND / 2), middle - BAND / 2, snapSizeX(Math.max(BAND, end - start + BAND)), BAND);
        for (int i = 0; i < marks.size(); i++) {
            dots.get(i).setCenterX(DOT + (marks.get(i).value() - from) / span * room);
            dots.get(i).setCenterY(middle);
        }
        placeNames(true, 0, width);
        placeNames(false, middle + DOT + 3, width);
    }

    /** Each name centred at its mark, then pushed apart from left to right and back from the right edge. */
    private void placeNames(boolean upper, double y, double width) {
        List<Integer> row = new ArrayList<>();
        for (int i = 0; i < marks.size(); i++) if (marks.get(i).above() == upper && !marks.get(i).name().isEmpty()) row.add(i);
        row.sort(Comparator.comparingDouble(i -> marks.get(i).value()));
        double[] x = new double[row.size()], wide = new double[row.size()];
        for (int k = 0; k < x.length; k++) {
            wide[k] = Math.ceil(names.get(row.get(k)).prefWidth(-1));
            x[k] = Math.max(k == 0 ? 0 : x[k - 1] + wide[k - 1] + GAP, dots.get(row.get(k)).getCenterX() - wide[k] / 2);
        }
        double limit = width;
        for (int k = x.length - 1; k >= 0; k--) {
            x[k] = Math.min(x[k], limit - wide[k]);
            limit = x[k] - GAP;
        }
        for (int k = 0; k < x.length; k++) names.get(row.get(k)).resizeRelocate(snapPositionX(Math.max(0, x[k])), y, wide[k], TEXT);
    }

    @Override protected double computePrefHeight(double width) {
        return (above ? TEXT + 3 : 0) + 2 * DOT + 2 + (below ? TEXT + 2 : 0);
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return 220;
    }

    @Override protected double computeMinWidth(double height) {
        return 100;
    }
}
