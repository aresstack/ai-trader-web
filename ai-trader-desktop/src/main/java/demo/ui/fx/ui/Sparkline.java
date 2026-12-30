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
 */
public final class Sparkline extends Region {
    /** Room for the round line ends and the point at the end. */
    private static final double INSET = 2;
    /** Below this width the point at the end would hide more of the line than it explains. */
    private static final double POINT_FROM = 36;

    private final Path area = new Path();
    private final Path line = new Path();
    private final Line reference = new Line();
    private final Circle end = new Circle(1.8);
    private double[] places = {};
    private double[] values = {};
    private double base = Double.NaN;

    public Sparkline() {
        getStyleClass().add("sparkline");
        area.getStyleClass().add("area");
        line.getStyleClass().add("line");
        reference.getStyleClass().add("reference");
        end.getStyleClass().add("end");
        for (var shape : List.of(area, reference, line, end)) {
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
        List<Double> even = new ArrayList<>(values.size());
        for (int i = 0; i < values.size(); i++) even.add(values.size() == 1 ? 0 : (double) i / (values.size() - 1));
        show(even, values, reference);
    }

    /**
     * Values at their own places.
     *
     * @param places    ascending, 0 for the left edge and 1 for the right one; one for each value
     * @param reference the price the course is measured against; {@code null} measures against the first value
     */
    public void show(List<Double> places, List<? extends Number> values, Number reference) {
        if (places.size() != values.size()) throw new IllegalArgumentException("a place for each value");
        this.places = places.stream().mapToDouble(place -> Math.max(0, Math.min(1, place))).toArray();
        this.values = values.stream().mapToDouble(Number::doubleValue).toArray();
        base = reference == null ? Double.NaN : reference.doubleValue();
        double from = reference != null ? base : this.values.length == 0 ? 0 : this.values[0];
        double last = this.values.length == 0 ? 0 : this.values[this.values.length - 1];
        getStyleClass().removeAll("up", "down", "flat");
        getStyleClass().add(last > from ? "up" : last < from ? "down" : "flat");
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
        line.setVisible(drawn && values.length > 1);
        area.setVisible(drawn && values.length > 1);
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
        List<double[]> points = points(width);
        line.getElements().clear();
        area.getElements().clear();
        double floor = snapPositionY(measured ? scale.y(base) : INSET + height);
        area.getElements().add(new MoveTo(scale.x(points.get(0)[0]), floor));
        for (double[] point : points) {
            double x = scale.x(point[0]);
            double y = scale.y(point[1]);
            line.getElements().add(line.getElements().isEmpty() ? new MoveTo(x, y) : new LineTo(x, y));
            area.getElements().add(new LineTo(x, y));
        }
        double[] last = points.get(points.size() - 1);
        area.getElements().add(new LineTo(scale.x(last[0]), floor));
        if (measured) {
            // On the middle of a pixel row the line stays one pixel thin.
            double y = Math.floor(scale.y(base)) + 0.5;
            reference.setStartX(INSET);
            reference.setEndX(INSET + width);
            reference.setStartY(y);
            reference.setEndY(y);
        }
        end.setCenterX(scale.x(last[0]));
        end.setCenterY(scale.y(last[1]));
    }

    /** At most a few points per pixel: of what falls together only the first, lowest, highest and last value count. */
    private List<double[]> points(double width) {
        List<double[]> result = new ArrayList<>();
        int buckets = (int) Math.max(8, width);
        if (values.length <= buckets * 3) {
            for (int i = 0; i < values.length; i++) result.add(new double[]{places[i], values[i]});
            return result;
        }
        int start = 0;
        while (start < values.length) {
            int bucket = (int) (places[start] * buckets);
            int low = start;
            int high = start;
            int stop = start;
            while (stop + 1 < values.length && (int) (places[stop + 1] * buckets) == bucket) {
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
