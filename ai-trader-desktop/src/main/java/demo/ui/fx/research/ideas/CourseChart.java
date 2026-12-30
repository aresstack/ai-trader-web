package demo.ui.fx.research.ideas;

import demo.ui.fx.present.Presentable;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.text.Font;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.DoubleFunction;
import java.util.function.Function;

/**
 * How a few sums developed over the same days: a line for each, with its name and its newest value at the right end.
 * The dashed line is where all of them began. Colours come from the style sheet.
 */
final class CourseChart extends Region implements Presentable {
    record Step(LocalDate day, double value) {
    }

    /** @param style the class that gives the line and its name their colour */
    record Course(String id, String name, String style, List<Step> steps) {
        Course {
            steps = List.copyOf(steps);
        }

        /** The value at the end of a day; {@code null} before the first one. */
        Double at(LocalDate day) {
            Double value = null;
            for (Step step : steps) {
                if (step.day().isAfter(day)) break;
                value = step.value();
            }
            return value;
        }
    }

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    /** The height of a picture beside a name. */
    static final double SIGN = 16;
    private static final double TOP = 6, BOTTOM = 16, GAP = 6, LABEL = 15;

    private final String heading;
    private final Line pointer = new Line();
    private final Label told = new Label();
    private List<Course> courses = List.of();
    private double ground;
    private DoubleFunction<String> words = String::valueOf;
    private Scale scale;
    private String pointed;
    private Painted painted;
    private final Function<String, Node> signs;
    /** The height a name takes, with its picture. */
    private final double label;

    /** @param heading what the lines are, for the advisors */
    CourseChart(String heading) {
        this(heading, null);
    }

    /** @param signs a small picture beside the name of a line, {@value #SIGN} pixels high, found by the line's id; {@code null} for no pictures */
    CourseChart(String heading, Function<String, Node> signs) {
        this.heading = heading;
        this.signs = signs == null ? id -> null : signs;
        label = signs == null ? LABEL : SIGN + 2;
        getStyleClass().add("course-chart");
        pointer.getStyleClass().add("pointer");
        pointer.setVisible(false);
        told.getStyleClass().add("caption");
        told.setVisible(false);
        setMinSize(160, 90);
        setPrefHeight(150);
        setOnMouseMoved(event -> tell(event.getX()));
        setOnMouseExited(event -> tell(-1));
    }

    /**
     * @param shown  the lines, the most important one last; a line without steps is left out
     * @param begin  the value all of them began at
     * @param say    a value as the user reads it
     */
    void show(List<Course> shown, double begin, DoubleFunction<String> say) {
        courses = shown.stream().filter(course -> !course.steps().isEmpty()).toList();
        ground = begin;
        words = say;
        pointed = null;
        requestLayout();
    }

    /** Everything the picture depends on. The labels are measured in it, so the font counts, and in another scene they get another style. */
    private record Painted(double width, double height, List<Course> courses, double ground, DoubleFunction<String> words, String pointed, Scene scene, Font font) {
    }

    private Painted now() {
        return new Painted(getWidth(), getHeight(), courses, ground, words, pointed, getScene(), told.getFont());
    }

    private record Scale(LocalDate first, long days, double width, double low, double high, double height) {
        double x(LocalDate day) {
            return 2 + (days == 0 ? width : (day.toEpochDay() - first.toEpochDay()) * width / days);
        }

        double y(double value) {
            return high > low ? TOP + (high - value) / (high - low) * height : TOP + height / 2;
        }
    }

    @Override protected void layoutChildren() {
        // The window around is laid out again and again; that alone changes nothing here.
        if (now().equals(painted)) return;
        paint();
        painted = now();
    }

    private void paint() {
        getChildren().clear();
        double height = getHeight() - TOP - BOTTOM;
        if (courses.isEmpty() || getWidth() <= 0 || height <= 0) return;
        List<Label> names = new ArrayList<>();
        for (Course course : courses) {
            Label name = new Label(course.name() + " " + words.apply(course.steps().getLast().value()));
            name.getStyleClass().addAll("course-name", course.style());
            name.setGraphic(signs.apply(course.id()));
            add(name);
            names.add(name);
        }
        double right = names.stream().mapToDouble(name -> Math.ceil(name.prefWidth(-1))).max().orElse(40) + GAP + 2;
        LocalDate first = courses.stream().map(course -> course.steps().getFirst().day()).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate last = courses.stream().map(course -> course.steps().getLast().day()).max(Comparator.naturalOrder()).orElseThrow();
        double low = ground, high = ground;
        for (Course course : courses) {
            for (Step step : course.steps()) {
                low = Math.min(low, step.value());
                high = Math.max(high, step.value());
            }
        }
        scale = new Scale(first, last.toEpochDay() - first.toEpochDay(), Math.max(20, getWidth() - 4 - right), low, high, height);

        months(first, last, height);
        Line begin = new Line(0, crisp(scale.y(ground)), getWidth() - right, crisp(scale.y(ground)));
        begin.getStyleClass().add("ground");
        add(begin);
        for (Course course : courses) add(path(course));
        names(names, getWidth() - right + GAP);
        pointer.setStartY(TOP);
        pointer.setEndY(TOP + height);
        add(pointer);
        add(told);
    }

    private Path path(Course course) {
        Path path = new Path();
        path.getStyleClass().addAll("course-line", course.style());
        if (course.id().equals(pointed)) path.getStyleClass().add("shown");
        for (Step step : course.steps()) {
            double x = scale.x(step.day()), y = scale.y(step.value());
            path.getElements().add(path.getElements().isEmpty() ? new MoveTo(x, y) : new LineTo(x, y));
        }
        return path;
    }

    private void months(LocalDate first, LocalDate last, double height) {
        double free = 0;
        for (LocalDate month = first.withDayOfMonth(1).plusMonths(1); !month.isAfter(last); month = month.plusMonths(1)) {
            double x = crisp(scale.x(month));
            Line tick = new Line(x, TOP, x, TOP + height);
            tick.getStyleClass().add("month");
            add(tick);
            if (x + 3 < free) continue;
            Label name = new Label(MONTH.format(month).replace(".", ""));
            name.getStyleClass().add("caption");
            add(name);
            place(name, x + 3, TOP + height + 1);
            free = x + 3 + name.getWidth() + 6;
        }
    }

    /** The names at the ends of their lines; those of lines that end close together stand below each other. */
    private void names(List<Label> names, double x) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < courses.size(); i++) order.add(i);
        order.sort(Comparator.comparingDouble(i -> scale.y(courses.get(i).steps().getLast().value())));
        double free = 0;
        for (int i : order) {
            double top = Math.max(free, Math.min(getHeight() - label * (order.size() - order.indexOf(i)), scale.y(courses.get(i).steps().getLast().value()) - label / 2));
            place(names.get(i), x, top);
            free = top + label;
        }
    }

    private void add(Node node) {
        node.setManaged(false);
        node.setMouseTransparent(true);
        getChildren().add(node);
        node.applyCss();
    }

    private static double crisp(double value) {
        return Math.floor(value) + 0.5;
    }

    private static void place(Label label, double x, double y) {
        label.resizeRelocate(Math.round(x), Math.round(y), Math.ceil(label.prefWidth(-1)), Math.ceil(label.prefHeight(-1)));
    }

    /** The day below the pointer with all values of it. */
    private void tell(double x) {
        boolean there = scale != null && !courses.isEmpty() && x >= 0 && x <= scale.width() + 4;
        pointer.setVisible(there);
        told.setVisible(there);
        if (!there) return;
        LocalDate day = scale.first().plusDays(Math.clamp(Math.round((x - 2) * scale.days() / scale.width()), 0, scale.days()));
        double at = crisp(scale.x(day));
        pointer.setStartX(at);
        pointer.setEndX(at);
        List<String> values = new ArrayList<>();
        for (Course course : courses.reversed()) {
            Double value = course.at(day);
            if (value != null) values.add(course.name() + " " + words.apply(value));
        }
        told.setText(DAY.format(day) + ": " + String.join(", ", values));
        place(told, Math.min(at + 6, Math.max(0, scale.width() - told.prefWidth(-1))), 0);
    }

    // ---- for the advisors

    @Override public String heading() {
        return heading;
    }

    @Override public List<Item> items() {
        return courses.reversed().stream().map(course -> new Item(course.id(), course.name() + " " + words.apply(course.steps().getLast().value()))).toList();
    }

    @Override public Optional<Spot> show(String id) {
        if (scale == null || courses.stream().noneMatch(course -> course.id().equals(id))) return Optional.empty();
        pointed = id;
        requestLayout();
        return Optional.of(new Spot(this, () -> spot(id)));
    }

    private Bounds spot(String id) {
        return courses.stream().filter(course -> course.id().equals(id)).findFirst().map(course -> {
            Step last = course.steps().getLast();
            return (Bounds) new BoundingBox(scale.x(last.day()) - 30, scale.y(last.value()) - label / 2, getWidth() - scale.x(last.day()) + 30, label);
        }).orElse(null);
    }

    @Override public void release() {
        pointed = null;
        requestLayout();
    }
}
