package demo.ui.fx.research.volatility;

import com.aresstack.aitrader.application.volatility.VolatilityText;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The fluctuation of the last twelve months as a small picture: what there was, what was expected, and the band in which
 * it usually lay. Under the mouse it tells the day and both values.
 */
final class VolatilityCurve extends Region {
    private static final double TOP = 6, AXIS = 16, SCALE = 34, POINT = 3;
    private static final int LINES = 2;
    /** After a longer gap nothing is known about the days between, so no line pretends to. */
    private static final int LONGEST_GAP = 10;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yy", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final Rectangle band = new Rectangle();
    private final List<Line> grid = new ArrayList<>();
    private final List<Label> levels = new ArrayList<>();
    private final Path actualLine = path("volatility-actual-line");
    private final Path expectedLine = path("volatility-expected-line");
    private final Circle now = new Circle(POINT);
    private final Line cursor = new Line();
    private final Label told = new Label();
    private final Label from = label("caption"), to = label("caption");
    private List<VolatilityPoint> actual = List.of();
    private List<VolatilityPoint> expected = List.of();
    private VolatilityProfile.Span usual;
    private LocalDate first, last;
    private double highest;

    VolatilityCurve() {
        getStyleClass().add("volatility-curve");
        setId("volatility-curve");
        band.getStyleClass().add("volatility-band");
        now.getStyleClass().add("volatility-now");
        cursor.getStyleClass().add("volatility-cursor");
        told.getStyleClass().add("volatility-told");
        getChildren().add(band);
        for (int i = 0; i <= LINES; i++) {
            Line line = new Line();
            line.getStyleClass().add("volatility-grid");
            grid.add(line);
            levels.add(label("caption"));
        }
        getChildren().addAll(grid);
        getChildren().addAll(levels);
        getChildren().addAll(actualLine, expectedLine, now, cursor, from, to, told);
        getChildren().forEach(child -> child.setManaged(false));
        cursor.setVisible(false);
        told.setVisible(false);
        setMinHeight(84);
        setPrefHeight(130);
        setOnMouseMoved(event -> tell(event.getX()));
        setOnMouseExited(event -> {
            cursor.setVisible(false);
            told.setVisible(false);
        });
    }

    private static Path path(String style) {
        Path path = new Path();
        path.getStyleClass().add(style);
        return path;
    }

    private static Label label(String style) {
        Label label = new Label();
        label.getStyleClass().add(style);
        return label;
    }

    /** @param usual the band to paint behind; null for none */
    void show(List<VolatilityPoint> actual, List<VolatilityPoint> expected, VolatilityProfile.Span usual) {
        this.actual = actual;
        this.expected = expected;
        this.usual = usual;
        first = last = null;
        double top = usual == null ? 0 : usual.wild();
        for (List<VolatilityPoint> course : List.of(actual, expected)) {
            for (VolatilityPoint point : course) {
                if (first == null || point.day().isBefore(first)) first = point.day();
                if (last == null || point.day().isAfter(last)) last = point.day();
                top = Math.max(top, point.volatility());
            }
        }
        highest = round(top);
        requestLayout();
    }

    boolean empty() {
        return first == null || !first.isBefore(last);
    }

    /** The next even level, so that the lines carry round numbers. */
    private static double round(double top) {
        double step = top > 1 ? 0.5 : top > 0.4 ? 0.2 : 0.1;
        return Math.max(step, Math.ceil(top * 1.02 / step) * step);
    }

    private double plotWidth() {
        return Math.max(1, getWidth() - SCALE);
    }

    private double plotHeight() {
        return Math.max(1, getHeight() - TOP - AXIS);
    }

    private double x(LocalDate day) {
        return (plotWidth() - POINT) * ChronoUnit.DAYS.between(first, day) / Math.max(1, ChronoUnit.DAYS.between(first, last));
    }

    private double y(double volatility) {
        return TOP + plotHeight() * (1 - Math.min(1, volatility / highest));
    }

    @Override protected void layoutChildren() {
        boolean drawn = !empty();
        getChildren().forEach(child -> {
            if (child != cursor && child != told) child.setVisible(drawn);
        });
        if (!drawn) return;
        double width = plotWidth();
        for (int i = 0; i <= LINES; i++) {
            double level = highest * i / LINES, y = Math.floor(y(level)) + 0.5;
            Line line = grid.get(i);
            line.setStartX(0);
            line.setEndX(width);
            line.setStartY(y);
            line.setEndY(y);
            Label name = levels.get(i);
            name.setText(VolatilityText.percent(level));
            name.autosize();
            name.relocate(getWidth() - name.getWidth(), Math.max(0, y - name.getHeight() / 2));
        }
        band.setVisible(usual != null);
        if (usual != null) {
            band.setX(0);
            band.setWidth(width);
            band.setY(y(usual.wild()));
            band.setHeight(Math.max(1, y(usual.calm()) - y(usual.wild())));
        }
        draw(actualLine, actual);
        draw(expectedLine, expected);
        now.setVisible(!expected.isEmpty());
        if (!expected.isEmpty()) {
            VolatilityPoint newest = expected.getLast();
            now.setCenterX(x(newest.day()));
            now.setCenterY(y(newest.volatility()));
        }
        from.setText(MONTH.format(first));
        to.setText(MONTH.format(last));
        from.autosize();
        to.autosize();
        from.relocate(0, getHeight() - from.getHeight());
        to.relocate(width - to.getWidth(), getHeight() - to.getHeight());
        to.setVisible(width > from.getWidth() + to.getWidth() + 12);
    }

    private void draw(Path path, List<VolatilityPoint> course) {
        path.getElements().clear();
        LocalDate before = null;
        for (VolatilityPoint point : course) {
            double x = x(point.day()), y = y(point.volatility());
            boolean gap = before == null || ChronoUnit.DAYS.between(before, point.day()) > LONGEST_GAP;
            path.getElements().add(gap ? new MoveTo(x, y) : new LineTo(x, y));
            before = point.day();
        }
    }

    private void tell(double x) {
        if (empty() || x > plotWidth()) return;
        LocalDate day = first.plusDays(Math.round(x / (plotWidth() - POINT) * ChronoUnit.DAYS.between(first, last)));
        VolatilityPoint was = at(actual, day), wanted = at(expected, day);
        cursor.setVisible(was != null || wanted != null);
        told.setVisible(cursor.isVisible());
        if (!cursor.isVisible()) return;
        double place = Math.floor(x((was != null ? was : wanted).day())) + 0.5;
        cursor.setStartX(place);
        cursor.setEndX(place);
        cursor.setStartY(TOP);
        cursor.setEndY(TOP + plotHeight());
        told.setText(DAY.format((was != null ? was : wanted).day()) + (wanted == null ? "" : "\nerwartet " + VolatilityText.percent(wanted.volatility()))
                + (was == null ? "" : "\ntatsächlich " + VolatilityText.percent(was.volatility())));
        told.applyCss();
        told.autosize();
        told.relocate(place + 8 + told.getWidth() <= plotWidth() ? place + 8 : Math.max(0, place - 8 - told.getWidth()), TOP);
    }

    /** The value of the day or of the last one before it, over a weekend. */
    private static VolatilityPoint at(List<VolatilityPoint> course, LocalDate day) {
        VolatilityPoint found = null;
        for (VolatilityPoint point : course) {
            if (point.day().isAfter(day)) break;
            found = point;
        }
        return found == null || ChronoUnit.DAYS.between(found.day(), day) > 5 ? null : found;
    }
}
