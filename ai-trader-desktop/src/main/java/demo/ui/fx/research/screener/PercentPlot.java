package demo.ui.fx.research.screener;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Circle;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * A few courses in percent since the start of a period, for comparing them: a grid of round percentages, a line for each course
 * with its last value at the end, and the day under the mouse. The colours stand in the style sheet of the window.
 */
public final class PercentPlot extends Pane {
    /**
     * @param style  of its line and its dots, e.g. "own"
     * @param values one for each day; NaN where there is none
     */
    public record Course(String style, double[] values) {
        double last() {
            return values.length == 0 ? Double.NaN : values[values.length - 1];
        }
    }

    private static final double FOOT = 15, TOP = 6, TEXT = 14;
    /** With more days the foot names months. */
    private static final int MONTHS = 45;
    /** The room of the longest name of a month with a gap behind it. */
    private static final double NAMED = 38;
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d.M.", Locale.GERMAN);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM", Locale.GERMAN);

    private final Path between = new Path();
    private final Line hair = new Line();
    private final List<Path> lines = new ArrayList<>();
    private final List<Circle> dots = new ArrayList<>();
    private final List<Label> ends = new ArrayList<>();
    private final List<Line> levels = new ArrayList<>();
    private final List<Label> scale = new ArrayList<>(), dates = new ArrayList<>();
    private IntConsumer onPointed = day -> { };
    private List<LocalDate> days = List.of();
    private List<Course> courses = List.of();
    private boolean filled;
    private double[] xs = {};
    private double low, high;

    public PercentPlot() {
        getStyleClass().add("percent-plot");
        between.getStyleClass().add("between");
        hair.getStyleClass().add("hair");
        between.setManaged(false);
        hair.setManaged(false);
        getChildren().addAll(between, hair);
        setMinSize(120, 70);
        setPrefSize(360, 190);
        setOnMouseMoved(event -> point(event.getX()));
        setOnMouseExited(event -> point(-1));
        widthProperty().addListener((observable, before, now) -> draw());
        heightProperty().addListener((observable, before, now) -> draw());
    }

    /**
     * @param days    one for each value, oldest first
     * @param courses the most important one last, it lies on top of the others
     * @param filled  whether the area between the first two is tinted
     */
    public void show(List<LocalDate> days, List<Course> courses, boolean filled) {
        this.days = days;
        this.courses = List.copyOf(courses);
        this.filled = filled;
        draw();
    }

    /** Told which day the mouse points at, -1 for none. */
    public void onPointed(IntConsumer listener) {
        onPointed = listener;
    }

    /** Where a day stands from left to right; NaN while nothing is drawn. */
    public double at(int day) {
        return day < 0 || day >= xs.length ? Double.NaN : xs[day];
    }

    // ── The day under the mouse ─────────────────────────────────

    private void point(double x) {
        int day = -1;
        if (x >= 0 && xs.length > 1 && x <= xs[xs.length - 1] + 8 && x >= xs[0] - 8) {
            day = 0;
            for (int i = 1; i < xs.length; i++) if (Math.abs(xs[i] - x) < Math.abs(xs[day] - x)) day = i;
        }
        onPointed.accept(day);
        mark(day);
    }

    private void mark(int day) {
        boolean on = day >= 0 && day < xs.length;
        hair.setVisible(on);
        for (int i = 0; i < dots.size(); i++) {
            boolean there = on && i < courses.size() && !Double.isNaN(courses.get(i).values()[day]);
            dots.get(i).setVisible(there);
            if (!there) continue;
            dots.get(i).setCenterX(xs[day]);
            dots.get(i).setCenterY(y(courses.get(i).values()[day]));
        }
        if (!on) return;
        double x = Math.rint(xs[day]) + 0.5;
        hair.setStartX(x);
        hair.setEndX(x);
        hair.setStartY(0);
        hair.setEndY(getHeight() - FOOT);
    }

    // ── The picture ─────────────────────────────────────────────

    private double y(double value) {
        return TOP + (high - value) / (high - low) * Math.max(1, getHeight() - FOOT - TOP - 4);
    }

    private Label text(List<Label> known, int index, String style) {
        while (known.size() <= index) {
            Label label = new Label();
            label.getStyleClass().add(style);
            label.setManaged(false);
            known.add(label);
            getChildren().add(label);
        }
        Label label = known.get(index);
        label.setVisible(true);
        return label;
    }

    private void put(Label label, double x, double y) {
        label.applyCss();
        label.resizeRelocate(Math.rint(x), Math.rint(y), Math.ceil(label.prefWidth(-1)), TEXT);
    }

    /** A line, a dot and an end value for each course, in its own style. */
    private void parts() {
        while (lines.size() < courses.size()) {
            Path line = new Path();
            Circle dot = new Circle(3);
            Label end = new Label("", new Circle(3));
            for (Node node : List.of(line, dot, end)) node.setManaged(false);
            // Lines below the hair, dots and numbers above it.
            getChildren().add(getChildren().indexOf(hair), line);
            getChildren().addAll(dot, end);
            lines.add(line);
            dots.add(dot);
            ends.add(end);
        }
        for (int i = 0; i < courses.size(); i++) {
            String style = courses.get(i).style();
            lines.get(i).getStyleClass().setAll("group-line", style);
            dots.get(i).getStyleClass().setAll("dot", style);
            // The numbers are written like all others; the dot before them says whose they are.
            ends.get(i).getStyleClass().setAll("label", "end");
            ends.get(i).getGraphic().getStyleClass().setAll("dot", style);
        }
    }

    private void draw() {
        parts();
        for (Node node : getChildren()) node.setVisible(false);
        between.getElements().clear();
        lines.forEach(line -> line.getElements().clear());
        xs = new double[0];
        double width = getWidth(), height = getHeight();
        if (days.size() < 2 || courses.isEmpty() || width < 60 || height < 40) return;
        low = 0;
        high = 0;
        for (Course course : courses) {
            for (double value : course.values()) {
                if (Double.isNaN(value)) continue;
                low = Math.min(low, value);
                high = Math.max(high, value);
            }
        }
        if (high - low < 0.5) {
            high += 0.25;
            low -= 0.25;
        }
        double margin = (high - low) * 0.06;
        high += margin;
        low -= margin;

        double widest = 0;
        for (int i = 0; i < courses.size(); i++) {
            double last = courses.get(i).last();
            if (Double.isNaN(last)) continue;
            Label end = ends.get(i);
            end.setText(Change.percent(last, 1));
            end.setVisible(true);
            end.applyCss();
            widest = Math.max(widest, Math.ceil(end.prefWidth(-1)));
        }
        double right = width - widest - 6;
        double left = grid(right);
        xs = new double[days.size()];
        for (int i = 0; i < xs.length; i++) xs[i] = left + (right - 5 - left) * i / (xs.length - 1);
        for (int i = 0; i < courses.size(); i++) line(lines.get(i), courses.get(i).values());
        if (filled && courses.size() > 1) between(courses.get(0).values(), courses.get(1).values());
        ends(right);
        foot(left, right);
    }

    /** Of ten years there are several days on each pixel; one of them is enough. */
    private boolean drawn(int day) {
        return day == 0 || day == xs.length - 1 || Math.floor(xs[day]) != Math.floor(xs[day - 1]);
    }

    private void line(Path path, double[] values) {
        boolean open = false;
        for (int i = 0; i < xs.length; i++) {
            if (Double.isNaN(values[i])) {
                open = false;
            } else if (drawn(i) || !open) {
                path.getElements().add(open ? new LineTo(xs[i], y(values[i])) : new MoveTo(xs[i], y(values[i])));
                open = true;
            }
        }
        path.setVisible(!path.getElements().isEmpty());
    }

    private void between(double[] one, double[] other) {
        for (int i = 0; i < xs.length; i++) between.getElements().add(i == 0 ? new MoveTo(xs[i], y(one[i])) : new LineTo(xs[i], y(one[i])));
        for (int i = xs.length - 1; i >= 0; i--) between.getElements().add(new LineTo(xs[i], y(other[i])));
        between.getElements().add(new ClosePath());
        between.setVisible(true);
    }

    /** Lines at round percentages, their numbers at the left edge. Returns where the drawing begins. */
    private double grid(double right) {
        double step = step((high - low) / Math.max(2, Math.min(5, (getHeight() - FOOT) / 38)));
        int count = 0;
        double widest = 0;
        for (double level = Math.ceil(low / step) * step; level <= high; level += step) {
            Label label = text(scale, count++, "tick");
            double value = Math.abs(level) < step / 2 ? 0 : level;
            label.setText(Change.percent(value, step < 1 ? 1 : 0));
            label.applyCss();
            widest = Math.max(widest, Math.ceil(label.prefWidth(-1)));
            label.setUserData(value);
        }
        double left = widest + 6;
        for (int i = 0; i < count; i++) {
            double value = (double) scale.get(i).getUserData(), y = Math.rint(y(value)) + 0.5;
            while (levels.size() <= i) {
                Line line = new Line();
                line.setManaged(false);
                levels.add(line);
                getChildren().addFirst(line);
            }
            Line line = levels.get(i);
            line.getStyleClass().setAll(value == 0 ? "zero" : "level");
            line.setStartX(left);
            line.setEndX(right - 2);
            line.setStartY(y);
            line.setEndY(y);
            line.setVisible(true);
            put(scale.get(i), widest - Math.ceil(scale.get(i).prefWidth(-1)), y - TEXT / 2 - 1);
        }
        return left;
    }

    private static double step(double rough) {
        double unit = Math.pow(10, Math.floor(Math.log10(Math.max(rough, 0.01))));
        for (double round : new double[] {1, 2, 5}) if (unit * round >= rough) return unit * round;
        return unit * 10;
    }

    /** The last values beside their lines, moved apart where they would overlap; the order of the lines stays. */
    private void ends(double right) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < courses.size(); i++) if (!Double.isNaN(courses.get(i).last())) order.add(i);
        // The course on top is the last one, so of two equal ones it stands above.
        order.sort(Comparator.<Integer>comparingDouble(i -> -courses.get(i).last()).thenComparing(Comparator.reverseOrder()));
        double[] tops = order.stream().mapToDouble(i -> y(courses.get(i).last()) - TEXT / 2).toArray();
        spread(tops, TEXT - 1, 0, Math.max(0, getHeight() - TEXT));
        for (int i = 0; i < tops.length; i++) put(ends.get(order.get(i)), right, tops[i]);
    }

    /** Moves places that are too close apart, as little as possible: groups that touch are centred on where their members belong. */
    static void spread(double[] places, double least, double from, double to) {
        int count = places.length;
        double[] wanted = places.clone();
        int[] first = new int[count];
        double[] start = new double[count];
        int groups = 0;
        for (int i = 0; i < count; i++) {
            first[groups] = i;
            start[groups] = wanted[i];
            groups++;
            while (true) {
                int group = groups - 1, begin = first[group], size = i - begin + 1;
                double sum = 0;
                for (int k = 0; k < size; k++) sum += wanted[begin + k] - k * least;
                start[group] = Math.max(from, Math.min(Math.max(from, to - (size - 1) * least), sum / size));
                if (group == 0 || start[group - 1] + (begin - first[group - 1]) * least <= start[group]) break;
                groups--;
            }
        }
        for (int group = 0; group < groups; group++) {
            int end = group + 1 < groups ? first[group + 1] : count;
            for (int i = first[group]; i < end; i++) places[i] = start[group] + (i - first[group]) * least;
        }
    }

    /** The days of a short period, the months of a longer one, as many as there is room for, always equally far apart. */
    private void foot(double left, double right) {
        double free = left, y = getHeight() - FOOT + 1;
        int count = 0;
        boolean months = xs.length > MONTHS;
        int step = months((right - left) / xs.length * 21);
        for (int i = 0; i < xs.length; i++) {
            LocalDate day = days.get(i);
            boolean named = months ? i > 0 && day.getMonth() != days.get(i - 1).getMonth() && (day.getMonthValue() - 1) % step == 0 : i % 5 == 0;
            if (!named) continue;
            Label label = text(dates, count, "tick");
            label.setText(!months ? SHORT.format(day) : day.getMonthValue() == 1 ? String.valueOf(day.getYear()) : MONTH.format(day));
            label.applyCss();
            double wide = Math.ceil(label.prefWidth(-1)), x = months ? xs[i] : Math.max(left, xs[i] - wide / 2);
            if (x < free || x + wide > right + 4) {
                label.setVisible(false);
                continue;
            }
            put(label, x, y);
            free = x + wide + 6;
            count++;
        }
    }

    /** Every how many months one is named, so that the names do not touch: all of them, or those of a quarter, a half or a whole year. */
    static int months(double width) {
        for (int step : new int[] {1, 2, 3, 6}) if (step * width >= NAMED) return step;
        return 12;
    }
}
