package demo.ui.fx.research.sectors;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * How a group of shares went on beside the whole market, both in percent since the start of the period. The lighter area
 * between the two lines is the lead of the group, or what it lags behind. Under the mouse the numbers of that day appear.
 */
final class GroupChart extends VBox {
    /**
     * @param name   of the group
     * @param against name of the market
     * @param days   one for each value, oldest first
     * @param values of the group, the first is 0
     * @param market of the market on the same days; empty when the group is the market itself
     */
    record Course(String name, String against, List<LocalDate> days, double[] values, double[] market) {
        static final Course NONE = new Course("", "", List.of(), new double[0], new double[0]);

        boolean drawn() {
            return values.length > 1 && days.size() == values.length;
        }

        boolean compared() {
            return market.length == values.length && market.length > 0;
        }

        double last() {
            return values.length == 0 ? Double.NaN : values[values.length - 1];
        }

        double lastOfMarket() {
            return compared() ? market[market.length - 1] : Double.NaN;
        }
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d.M.", Locale.GERMAN);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM", Locale.GERMAN);

    private final Label own = name("own"), other = name("other");
    private final Label reading = new Label();
    private final HBox names = new HBox(10, own, other, reading);
    private final HBox head = new HBox(6, names);
    private final Plot plot = new Plot();
    private Course course = Course.NONE;

    GroupChart() {
        getStyleClass().add("group-chart");
        names.setAlignment(Pos.CENTER_LEFT);
        names.setMinWidth(0);
        HBox.setHgrow(names, Priority.ALWAYS);
        reading.getStyleClass().add("caption");
        reading.setMinWidth(0);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinHeight(16);
        VBox.setVgrow(plot, Priority.ALWAYS);
        getChildren().addAll(head, plot);
        setMinSize(0, 0);
        read(-1);
    }

    private static Label name(String style) {
        Line stroke = new Line(0, 0, 14, 0);
        stroke.getStyleClass().addAll("group-line", style);
        Label name = new Label("", stroke);
        name.getStyleClass().add("caption");
        name.setGraphicTextGap(5);
        name.setMinWidth(24);
        return name;
    }

    /** Puts controls of the chart at the right end of the line above it. */
    void tools(Node... controls) {
        head.getChildren().setAll(names);
        head.getChildren().addAll(controls);
    }

    void show(Course next) {
        course = next;
        own.setText(course.name());
        own.setTooltip(new Tooltip(course.name() + ", größere Unternehmen zählen mehr"));
        other.setText(course.against());
        read(-1);
        plot.draw();
    }

    Course course() {
        return course;
    }

    Node plot() {
        return plot;
    }

    private void read(int day) {
        boolean on = day >= 0 && course.drawn();
        own.setVisible(!on && !course.name().isEmpty());
        own.setManaged(own.isVisible());
        other.setVisible(!on && course.compared());
        other.setManaged(other.isVisible());
        reading.setVisible(on);
        reading.setManaged(on);
        if (on) reading.setText(DAY.format(course.days().get(day)) + ": " + course.name() + " " + Texts.percent(course.values()[day], 1)
                + (course.compared() ? ", " + course.against() + " " + Texts.percent(course.market()[day], 1) : ""));
    }

    /** The picture itself: a grid of percent, the two lines, the day under the mouse. */
    private final class Plot extends Pane {
        private static final double FOOT = 15, TOP = 6, TEXT = 14;

        private final Path between = path("between"), marketLine = path("group-line", "other"), ownLine = path("group-line", "own");
        private final Line hair = new Line();
        private final Circle dot = new Circle(3), otherDot = new Circle(3);
        private final List<Line> levels = new ArrayList<>();
        private final List<Label> scale = new ArrayList<>(), dates = new ArrayList<>();
        private final Label end = new Label(), otherEnd = new Label();
        private double[] xs = {};

        Plot() {
            hair.getStyleClass().add("hair");
            dot.getStyleClass().add("own");
            otherDot.getStyleClass().add("other");
            end.getStyleClass().addAll("end", "own");
            otherEnd.getStyleClass().addAll("end", "other");
            for (Node node : List.of(between, marketLine, ownLine, hair, otherDot, dot, end, otherEnd)) node.setManaged(false);
            getChildren().addAll(between, marketLine, ownLine, hair, otherDot, dot, end, otherEnd);
            setMinSize(120, 70);
            setPrefSize(360, 190);
            setOnMouseMoved(event -> point(event.getX()));
            setOnMouseExited(event -> point(-1));
            widthProperty().addListener((observable, before, now) -> draw());
            heightProperty().addListener((observable, before, now) -> draw());
        }

        private Path path(String... styles) {
            Path path = new Path();
            path.getStyleClass().addAll(styles);
            return path;
        }

        private void point(double x) {
            int day = -1;
            if (x >= 0 && xs.length > 1 && x <= xs[xs.length - 1] + 8 && x >= xs[0] - 8) {
                day = 0;
                for (int i = 1; i < xs.length; i++) if (Math.abs(xs[i] - x) < Math.abs(xs[day] - x)) day = i;
            }
            read(day);
            mark(day);
        }

        private void mark(int day) {
            boolean on = day >= 0 && day < xs.length;
            hair.setVisible(on);
            dot.setVisible(on);
            otherDot.setVisible(on && course.compared());
            if (!on) return;
            double x = Math.rint(xs[day]) + 0.5;
            hair.setStartX(x);
            hair.setEndX(x);
            hair.setStartY(0);
            hair.setEndY(getHeight() - FOOT);
            dot.setCenterX(xs[day]);
            dot.setCenterY(y(course.values()[day]));
            if (course.compared()) {
                otherDot.setCenterX(xs[day]);
                otherDot.setCenterY(y(course.market()[day]));
            }
        }

        private double low, high;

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

        private void draw() {
            for (Node node : getChildren()) node.setVisible(false);
            between.getElements().clear();
            ownLine.getElements().clear();
            marketLine.getElements().clear();
            xs = new double[0];
            double width = getWidth(), height = getHeight();
            if (!course.drawn() || width < 60 || height < 40) return;
            double[] values = course.values(), market = course.market();
            low = Math.min(0, Arrays.stream(values).min().orElse(0));
            high = Math.max(0, Arrays.stream(values).max().orElse(0));
            if (course.compared()) {
                low = Math.min(low, Arrays.stream(market).min().orElse(0));
                high = Math.max(high, Arrays.stream(market).max().orElse(0));
            }
            if (high - low < 0.5) {
                high += 0.25;
                low -= 0.25;
            }
            double margin = (high - low) * 0.06;
            high += margin;
            low -= margin;

            end.setText(Texts.percent(course.last(), 1));
            otherEnd.setText(Texts.percent(course.lastOfMarket(), 1));
            end.setVisible(true);
            otherEnd.setVisible(course.compared());
            end.applyCss();
            otherEnd.applyCss();
            double right = width - Math.ceil(Math.max(end.prefWidth(-1), course.compared() ? otherEnd.prefWidth(-1) : 0)) - 6;

            double left = grid(right);
            xs = new double[values.length];
            for (int i = 0; i < xs.length; i++) xs[i] = left + (right - 5 - left) * i / (xs.length - 1);
            line(ownLine, values);
            if (course.compared()) {
                line(marketLine, market);
                for (int i = 0; i < xs.length; i++) between.getElements().add(i == 0 ? new MoveTo(xs[i], y(values[i])) : new LineTo(xs[i], y(values[i])));
                for (int i = xs.length - 1; i >= 0; i--) between.getElements().add(new LineTo(xs[i], y(market[i])));
                between.getElements().add(new javafx.scene.shape.ClosePath());
                between.setVisible(true);
            }
            ends(right);
            days(left, right);
        }

        private void line(Path path, double[] values) {
            for (int i = 0; i < xs.length; i++) path.getElements().add(i == 0 ? new MoveTo(xs[i], y(values[i])) : new LineTo(xs[i], y(values[i])));
            path.setVisible(true);
        }

        /** Lines at round percentages, their numbers at the left edge. Returns where the drawing begins. */
        private double grid(double right) {
            double step = step((high - low) / Math.max(2, Math.min(5, (getHeight() - FOOT) / 38)));
            int count = 0;
            double widest = 0;
            for (double level = Math.ceil(low / step) * step; level <= high; level += step) {
                Label label = text(scale, count++, "tick");
                double value = Math.abs(level) < step / 2 ? 0 : level;
                label.setText(Texts.percent(value, step < 1 ? 1 : 0));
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

        private double step(double rough) {
            double unit = Math.pow(10, Math.floor(Math.log10(Math.max(rough, 0.01))));
            for (double round : new double[] {1, 2, 5}) if (unit * round >= rough) return unit * round;
            return unit * 10;
        }

        /** Both end values beside their lines, moved apart where they would overlap. */
        private void ends(double right) {
            double mine = y(course.last()) - TEXT / 2;
            if (!course.compared()) {
                put(end, right, mine);
                return;
            }
            double theirs = y(course.lastOfMarket()) - TEXT / 2;
            double missing = TEXT - 1 - Math.abs(mine - theirs);
            if (missing > 0) {
                boolean above = mine < theirs || mine == theirs && course.last() >= course.lastOfMarket();
                mine += above ? -missing / 2 : missing / 2;
                theirs += above ? missing / 2 : -missing / 2;
            }
            put(end, right, mine);
            put(otherEnd, right, theirs);
        }

        /** The months, or the days of a short period, as far as there is room. */
        private void days(double left, double right) {
            List<LocalDate> days = course.days();
            boolean months = days.size() > 45;
            double free = left, y = getHeight() - FOOT + 1;
            int count = 0;
            for (int i = 0; i < xs.length; i++) {
                LocalDate day = days.get(i);
                boolean named = months ? i > 0 && day.getMonth() != days.get(i - 1).getMonth() : i % 5 == 0;
                if (!named) continue;
                Label label = text(dates, count, "tick");
                label.setText(months ? day.getMonthValue() == 1 ? String.valueOf(day.getYear()) : MONTH.format(day) : SHORT.format(day));
                label.applyCss();
                double wide = Math.ceil(label.prefWidth(-1)), x = months ? xs[i] : Math.max(left, xs[i] - wide / 2);
                if (x < free || x + wide > right + 4) {
                    label.setVisible(false);
                    continue;
                }
                put(label, x, y);
                free = x + wide + 10;
                count++;
            }
        }
    }
}
