package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingText;
import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * The price over a period as one quiet line. The dashed line is where the period began, so one sees at a glance
 * whether the price stands above or below it. Highest and lowest price stand at the right edge; under the mouse the
 * price of that moment appears. Pauses of the exchange take no room.
 */
final class PriceCurve extends Region {
    private static final double FOOT = 15, INSET = 4, TEXT = 14;

    record Point(Instant time, double price) {
    }

    /**
     * @param reference the price the period is measured against, e.g. the close of the day before; null for the first point
     * @param days      true when a point stands for a whole day
     */
    record Course(List<Point> points, Double reference, String currency, boolean days) {
        static final Course NONE = new Course(List.of(), null, "", false);

        Course {
            points = List.copyOf(points);
        }

        double base() {
            return reference == null ? points.getFirst().price() : reference;
        }

        /** Change over the whole period in percent; null without enough points. */
        Double change() {
            return points.isEmpty() || base() <= 0 ? null : (points.getLast().price() / base() - 1) * 100;
        }

        /** The same course with the newest price at its end. */
        Course with(Point newest) {
            if (points.isEmpty()) return new Course(List.of(newest), reference, currency, days);
            Point last = points.getLast();
            if (newest.time().isBefore(last.time())) return this;
            boolean same = newest.time().getEpochSecond() / 60 == last.time().getEpochSecond() / 60;
            List<Point> next = new java.util.ArrayList<>(same ? points.subList(0, points.size() - 1) : points);
            next.add(newest);
            return new Course(next, reference, currency, days);
        }
    }

    private final ZoneId zone;
    private final Path area = new Path(), line = new Path();
    private final Line base = new Line(), hair = new Line();
    private final Circle end = new Circle(3), dot = new Circle(3.5);
    private final Label high = Bits.text("", "tick"), low = Bits.text("", "tick"), from = Bits.text("", "tick"), to = Bits.text("", "tick");
    private final Label reading = Bits.text("", "reading");
    private Course course = Course.NONE;
    private double[] xs = {}, ys = {};
    private int under = -1;

    PriceCurve(ZoneId zone) {
        this.zone = zone;
        getStyleClass().add("price-curve");
        area.getStyleClass().add("area");
        line.getStyleClass().add("line");
        base.getStyleClass().add("base");
        hair.getStyleClass().add("hair");
        end.getStyleClass().add("end");
        dot.getStyleClass().add("end");
        for (var shape : List.of(area, base, line, hair, end, dot)) shape.setManaged(false);
        getChildren().addAll(area, base, line, end, hair, dot, high, low, from, to, reading);
        setMinSize(120, 60);
        setPrefSize(340, 104);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        setOnMouseMoved(event -> read(event.getX()));
        setOnMouseExited(event -> read(-1));
        read(-1);
    }

    void show(Course next) {
        if (next.equals(course)) return;
        course = next;
        boolean drawn = course.points().size() > 1;
        for (Label label : List.of(high, low, from, to)) label.setVisible(drawn);
        for (var shape : List.of(area, base, line, end)) shape.setVisible(drawn);
        getStyleClass().removeAll("up", "down");
        if (drawn) {
            double top = course.points().stream().mapToDouble(Point::price).max().orElse(0), bottom = course.points().stream().mapToDouble(Point::price).min().orElse(0);
            high.setText(price(top));
            low.setText(price(bottom));
            from.setText(when(course.points().getFirst(), false));
            to.setText(when(course.points().getLast(), false));
            double now = course.points().getLast().price();
            if (now != course.base()) getStyleClass().add(now > course.base() ? "up" : "down");
        }
        read(-1);
        requestLayout();
    }

    Course course() {
        return course;
    }

    private static String price(double value) {
        return BriefingText.price(BigDecimal.valueOf(value), "");
    }

    private String when(Point point, boolean exact) {
        var at = point.time().atZone(zone);
        if (course.days()) return DateTimeFormatter.ofPattern(exact ? "d. MMMM yyyy" : "dd.MM.yy", Locale.GERMAN).format(at);
        boolean several = !course.points().getFirst().time().atZone(zone).toLocalDate().equals(course.points().getLast().time().atZone(zone).toLocalDate());
        return DateTimeFormatter.ofPattern(several ? exact ? "d. MMMM, HH:mm" : "dd.MM." : "HH:mm", Locale.GERMAN).format(at);
    }

    private void read(double x) {
        under = -1;
        if (x >= 0 && xs.length > 1 && x <= xs[xs.length - 1] + 6) {
            under = 0;
            for (int i = 1; i < xs.length; i++) if (Math.abs(xs[i] - x) < Math.abs(xs[under] - x)) under = i;
        }
        boolean on = under >= 0 && under < course.points().size();
        hair.setVisible(on);
        dot.setVisible(on);
        reading.setVisible(on);
        if (!on) return;
        Point point = course.points().get(under);
        reading.setText(BriefingText.price(BigDecimal.valueOf(point.price()), course.currency()) + "  " + when(point, true) + (course.days() ? "" : " Uhr"));
        requestLayout();
    }

    @Override protected void layoutChildren() {
        List<Point> points = course.points();
        if (points.size() < 2) {
            xs = ys = new double[0];
            return;
        }
        double ticks = Math.ceil(Math.max(high.prefWidth(-1), low.prefWidth(-1))) + 6;
        double width = Math.max(20, getWidth() - ticks), height = Math.max(20, getHeight() - FOOT - 2 * INSET);
        double top = Math.max(course.base(), points.stream().mapToDouble(Point::price).max().orElse(0));
        double bottom = Math.min(course.base(), points.stream().mapToDouble(Point::price).min().orElse(0));
        double span = top > bottom ? top - bottom : 1;
        xs = new double[points.size()];
        ys = new double[points.size()];
        line.getElements().clear();
        area.getElements().clear();
        double ground = INSET + height;
        for (int i = 0; i < xs.length; i++) {
            xs[i] = 3 + (width - 6) * i / (xs.length - 1);
            ys[i] = INSET + (top - points.get(i).price()) / span * height;
            line.getElements().add(i == 0 ? new MoveTo(xs[i], ys[i]) : new LineTo(xs[i], ys[i]));
            area.getElements().add(i == 0 ? new MoveTo(xs[i], ys[i]) : new LineTo(xs[i], ys[i]));
        }
        area.getElements().addAll(new LineTo(xs[xs.length - 1], ground), new LineTo(xs[0], ground), new javafx.scene.shape.ClosePath());
        double level = snapPositionY(INSET + (top - course.base()) / span * height) + 0.5;
        base.setStartX(0);
        base.setEndX(width);
        base.setStartY(level);
        base.setEndY(level);
        end.setCenterX(xs[xs.length - 1]);
        end.setCenterY(ys[ys.length - 1]);
        place(high, width + 6, INSET - 4);
        place(low, width + 6, ground - TEXT + 4);
        place(from, 0, getHeight() - FOOT + 1);
        place(to, width - Math.ceil(to.prefWidth(-1)), getHeight() - FOOT + 1);
        if (under >= 0 && under < xs.length) {
            hair.setStartX(snapPositionX(xs[under]) + 0.5);
            hair.setEndX(snapPositionX(xs[under]) + 0.5);
            hair.setStartY(0);
            hair.setEndY(ground);
            dot.setCenterX(xs[under]);
            dot.setCenterY(ys[under]);
            double wide = Math.ceil(reading.prefWidth(-1)), tall = Math.ceil(reading.prefHeight(-1));
            // Beside the hair on the side with more room, so it never covers what it describes.
            double x = xs[under] > getWidth() / 2 ? xs[under] - wide - 8 : xs[under] + 8;
            reading.resizeRelocate(snapPositionX(Math.max(0, Math.min(getWidth() - wide, x))), ys[under] < INSET + height / 2 ? ground - tall : 0, wide, tall);
        }
    }

    private void place(Label label, double x, double y) {
        label.resizeRelocate(snapPositionX(x), snapPositionY(y), Math.ceil(label.prefWidth(-1)), TEXT);
    }

    @Override public Orientation getContentBias() {
        return null;
    }
}
