package demo.ui.fx.research.sectors;

import demo.ui.fx.research.screener.Change;
import demo.ui.fx.research.screener.PercentPlot;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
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

    private final Label own = name("own"), other = name("other");
    private final Label reading = new Label();
    private final HBox names = new HBox(10, own, other, reading);
    private final HBox head = new HBox(6, names);
    private final PercentPlot plot = new PercentPlot();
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
        plot.onPointed(this::read);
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
        List<PercentPlot.Course> lines = new ArrayList<>();
        if (course.compared()) lines.add(new PercentPlot.Course("other", course.market()));
        if (course.drawn()) lines.add(new PercentPlot.Course("own", course.values()));
        plot.show(course.days(), lines, true);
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
        if (on) reading.setText(DAY.format(course.days().get(day)) + ": " + course.name() + " " + Change.percent(course.values()[day], 1)
                + (course.compared() ? ", " + course.against() + " " + Change.percent(course.market()[day], 1) : ""));
    }
}
