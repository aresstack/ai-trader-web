package demo.ui.fx.ui;

import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;

import java.util.ArrayList;
import java.util.List;

/**
 * A course of prices in the height of a table row, without axes and numbers. It is green when it
 * ends above the reference price, red when it ends below and grey when neither; a faint line marks
 * that price, so one sees at a glance whether the day ran above or below yesterday's close.
 *
 * <p>Values may stand at their own places from the left edge (0) to the right one (1): a day that
 * is half over then fills half the width. The size is up to the owner; the line follows it.
 *
 * <p>{@link #around} shows what one moment did to a price, e.g. a report: what was before it is pale.
 */
public final class Sparkline extends Region {
    /** Room for the round line ends and the point at the end. */
    private static final double INSET = 2;
    /** Below this width the point at the end would hide more of the line than it explains. */
    private static final double POINT_FROM = 36;

    private final Path area = new Path();
    private final Path line = new Path();
    private final Path before = new Path();
    private final Line reference = new Line();
    private final Line moment = new Line();
    private final Circle end = new Circle(1.8);
    private double[] places = {};
    private double[] values = {};
    private double base = Double.NaN;
    /** Position of the last value before the moment the course is about; negative without one. */
    private int known = -1;

    public Sparkline() {
        getStyleClass().add("sparkline");
        area.getStyleClass().add("area");
        line.getStyleClass().add("line");
        before.getStyleClass().add("before");
        reference.getStyleClass().add("reference");
        moment.getStyleClass().add("moment");
        end.getStyleClass().add("end");
        for (var shape : List.of(area, reference, moment, before, line, end)) {
            shape.setManaged(false);
            shape.setVisible(false);
            getChildren().add(shape);
        }
        setMouseTransparent(true);
        setMinSize(16, 8);
        setPrefSize(64, 18);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
    }

    /**
     * Values at equal distances over the whole width, e.g. the closes of candles.
     *
     * @param reference the price the course is measured against; {@code null} measures against the first value
     */
    public void show(List<? extends Number> values, Number reference) {
        show(evenly(values.size()), values, reference);
    }

    /**
     * What one moment did to a price: the course before it is pale, a fine upright line marks it, and what came after it
     * is measured against the last value before.
     *
     * @param values at equal distances over the whole width
     * @param known  position of the last value before the moment
     */
    public void around(List<? extends Number> values, int known) {
        show(evenly(values.size()), values, values.get(known), known);
    }

    private static List<Double> evenly(int count) {
        List<Double> even = new ArrayList<>(count);
        for (int i = 0; i < count; i++) even.add(count == 1 ? 0 : (double) i / (count - 1));
        return even;
    }

    /**
     * Values at their own places.
     *
     * @param places    ascending, 0 for the left edge and 1 for the right one; one for each value
     * @param reference the price the course is measured against; {@code null} measures against the first value
     */
    public void show(List<Double> places, List<? extends Number> values, Number reference) {
        show(places, values, reference, -1);
    }

    private void show(List<Double> places, List<? extends Number> values, Number reference, int known) {
        if (places.size() != values.size()) throw new IllegalArgumentException("a place for each value");
        this.known = known;
        this.places = places.stream().mapToDouble(place -> Math.max(0, Math.min(1, place))).toArray();
        this.values = values.stream().mapToDouble(Number::doubleValue).toArray();
        base = reference == null ? Double.NaN : reference.doubleValue();
        double from = reference != null ? base : this.values.length == 0 ? 0 : this.values[0];
        double last = this.values.length == 0 ? 0 : this.values[this.values.length - 1];
        StyleSwitch.choose(this, last > from ? "up" : last < from ? "down" : "flat", "up", "down", "flat");
        requestLayout();
    }

    /** Nothing to draw; the place in the row stays. */
    public void clear() {
        show(List.of(), List.of(), null);
    }

    public boolean empty() {
        return values.length == 0;
    }

    @Override protected void layoutChildren() {
        double width = getWidth() - 2 * INSET;
        double height = getHeight() - 2 * INSET;
        boolean drawn = values.length > 0 && width > 0 && height > 0;
        boolean measured = drawn && !Double.isNaN(base);
        int first = Math.max(0, known);
        line.setVisible(drawn && values.length - first > 1);
        area.setVisible(line.isVisible());
        before.setVisible(drawn && known > 0);
        moment.setVisible(drawn && known >= 0);
        reference.setVisible(measured);
        end.setVisible(drawn && (values.length == 1 || getWidth() >= POINT_FROM));
        if (!drawn) return;

        double low = measured ? base : Double.POSITIVE_INFINITY;
        double high = measured ? base : Double.NEGATIVE_INFINITY;
        for (double value : values) {
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        Scale scale = new Scale(low, high, width, height);
        area.getElements().clear();
        double floor = snapPositionY(measured ? scale.y(base) : INSET + height);
        area.getElements().add(new MoveTo(scale.x(places[first]), floor));
        for (double[] at : draw(line, first, values.length - 1, scale)) area.getElements().add(new LineTo(at[0], at[1]));
        area.getElements().add(new LineTo(scale.x(places[values.length - 1]), floor));
        if (before.isVisible()) draw(before, 0, first, scale);
        if (measured) {
            // On the middle of a pixel row the line stays one pixel thin.
            double y = Math.floor(scale.y(base)) + 0.5;
            reference.setStartX(INSET);
            reference.setEndX(INSET + width);
            reference.setStartY(y);
            reference.setEndY(y);
        }
        if (moment.isVisible()) {
            double x = Math.floor(scale.x(places[first])) + 0.5;
            moment.setStartX(x);
            moment.setEndX(x);
            moment.setStartY(0);
            moment.setEndY(getHeight());
        }
        end.setCenterX(scale.x(places[values.length - 1]));
        end.setCenterY(scale.y(values[values.length - 1]));
    }

    /** Draws one part of the course and says where its points lie. */
    private List<double[]> draw(Path path, int from, int to, Scale scale) {
        List<double[]> drawn = new ArrayList<>();
        path.getElements().clear();
        for (double[] point : points(from, to, scale.width())) {
            double[] at = {scale.x(point[0]), scale.y(point[1])};
            path.getElements().add(drawn.isEmpty() ? new MoveTo(at[0], at[1]) : new LineTo(at[0], at[1]));
            drawn.add(at);
        }
        return drawn;
    }

    /** At most a few points per pixel: of what falls together only the first, lowest, highest and last value count. */
    private List<double[]> points(int from, int to, double width) {
        List<double[]> result = new ArrayList<>();
        int buckets = (int) Math.max(8, width);
        if (to - from + 1 <= buckets * 3) {
            for (int i = from; i <= to; i++) result.add(new double[]{places[i], values[i]});
            return result;
        }
        int start = from;
        while (start <= to) {
            int bucket = (int) (places[start] * buckets);
            int low = start;
            int high = start;
            int stop = start;
            while (stop + 1 <= to && (int) (places[stop + 1] * buckets) == bucket) {
                stop++;
                if (values[stop] < values[low]) low = stop;
                if (values[stop] > values[high]) high = stop;
            }
            int[] kept = {start, Math.min(low, high), Math.max(low, high), stop};
            for (int i = 0; i < kept.length; i++) {
                if (i == 0 || kept[i] != kept[i - 1]) result.add(new double[]{places[kept[i]], values[kept[i]]});
            }
            start = stop + 1;
        }
        return result;
    }

    /** Places and values in pixels; a course without any movement lies in the middle. */
    private record Scale(double low, double high, double width, double height) {
        double x(double place) {
            return INSET + place * width;
        }

        double y(double value) {
            return high > low ? INSET + (high - value) / (high - low) * height : INSET + height / 2;
        }
    }
}
