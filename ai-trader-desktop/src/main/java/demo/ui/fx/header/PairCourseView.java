package demo.ui.fx.header;

import demo.ui.fx.ui.ChangeBadge;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * The small course shown when the mouse rests on the exchange rate: the last 24 hours as a line, green
 * when the rate stands above the last close and red below it, the average as a dashed line, and on top
 * the change in percent behind the round sign used for every change in the application.
 */
final class PairCourseView extends VBox {
    static final double WIDTH = 300;
    static final double HEIGHT = 96;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.GERMANY).withZone(ZoneId.systemDefault());

    private final Label percent = new Label();
    private final ChangeBadge badge = new ChangeBadge(percent);
    private final Label against = new Label();
    private final Canvas canvas = new Canvas(WIDTH, HEIGHT);
    private final Label range = new Label();
    private final Label from = new Label();
    private final Label until = new Label();
    private final Label detail = new Label();

    PairCourseView() {
        super(3);
        getStyleClass().add("pair-course");
        percent.getStyleClass().add("pair-course-change");
        HBox head = new HBox(8, badge, against);
        head.setAlignment(Pos.CENTER_LEFT);
        // The two ends of the time span stand under the ends of the line, like the labels of an axis.
        javafx.scene.layout.Region gap = new javafx.scene.layout.Region();
        HBox.setHgrow(gap, javafx.scene.layout.Priority.ALWAYS);
        HBox axis = new HBox(from, gap, until);
        axis.setMaxWidth(WIDTH);
        detail.getStyleClass().add("pair-course-detail");
        getChildren().addAll(head, canvas, axis, range, detail);
    }

    void show(PairHistory.Course course) {
        boolean known = course.change().isPresent();
        badge.setVisible(known);
        badge.setManaged(known);
        if (known) {
            badge.show(course.direction());
            percent.setText(String.format(Locale.GERMANY, "%.2f %%", Math.abs(course.change().getAsDouble())));
            against.setText("seit Schluss " + price(course.close().getAsDouble())
                    + (course.closeAt() == null ? " (Vortag laut Broker)" : " (" + CLOCK.format(course.closeAt()) + ")"));
        } else {
            against.setText("Kein Schlusskurs bekannt, daher keine Veränderung");
        }
        range.setText("Ø " + price(course.average()) + " · Hoch " + price(course.high()) + " · Tief " + price(course.low()));
        from.setText(CLOCK.format(course.points().get(0).time()));
        until.setText(CLOCK.format(course.points().get(course.points().size() - 1).time()));
        draw(course);
    }

    /** What the figure is and where its price comes from; stands under the course in place of the tooltip's own text. */
    void explain(String text) {
        detail.setText(text);
    }

    String changeText() {
        return badge.isVisible() ? percent.getText() : "";
    }

    String rangeText() {
        return range.getText();
    }

    private void draw(PairHistory.Course course) {
        boolean dark = demo.ui.fx.theme.ThemeManager.get().dark();
        Color up = demo.ui.fx.theme.PriceMovement.get().rising(Color.web(dark ? "#35b88a" : "#1e8e3e"), dark);
        Color down = Color.web(dark ? "#e06464" : "#c62828");
        Color quiet = Color.web(dark ? "#989faa" : "#555555");
        Color line = course.direction() < 0 ? down : course.direction() > 0 ? up : quiet;
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, WIDTH, HEIGHT);
        List<PairHistory.Point> points = course.points();
        double top = 4, bottom = HEIGHT - 4;
        // A day without movement still gets a band to stand in, so the line does not stick to an edge.
        double spread = Math.max(course.high() - course.low(), course.high() * 0.0002);
        double low = (course.high() + course.low()) / 2 - spread / 2;
        long start = points.get(0).time().toEpochMilli();
        double span = Math.max(1, points.get(points.size() - 1).time().toEpochMilli() - start);
        double[] xs = new double[points.size()], ys = new double[points.size()];
        for (int k = 0; k < points.size(); k++) {
            xs[k] = (points.get(k).time().toEpochMilli() - start) / span * (WIDTH - 1) + 0.5;
            ys[k] = bottom - (points.get(k).price() - low) / spread * (bottom - top);
        }
        g.setFill(Color.color(line.getRed(), line.getGreen(), line.getBlue(), 0.16));
        g.beginPath();
        g.moveTo(xs[0], HEIGHT);
        for (int k = 0; k < xs.length; k++) g.lineTo(xs[k], ys[k]);
        g.lineTo(xs[xs.length - 1], HEIGHT);
        g.closePath();
        g.fill();
        g.setStroke(quiet);
        g.setLineWidth(1);
        g.setLineDashes(4, 3);
        double average = Math.round(bottom - (course.average() - low) / spread * (bottom - top)) + 0.5;
        g.strokeLine(0, average, WIDTH, average);
        g.setLineDashes();
        g.setStroke(line);
        g.setLineWidth(1.5);
        g.strokePolyline(xs, ys, xs.length);
    }

    private static String price(double value) {
        return String.format(Locale.GERMANY, "%.4f", value);
    }
}
