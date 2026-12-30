package demo.ui.fx.account;

import com.aresstack.aitrader.application.depot.DepotCourse;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.Pos;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polyline;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

/** The course of a depot as a line, and an index as a pale one beside it, both in percent since the first day. */
public final class CourseView extends VBox {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);

    private final Polyline depot = new Polyline(), index = new Polyline();
    private final Line zero = new Line();
    private final Region picture = new Region() {
        {
            getChildren().addAll(zero, index, depot);
        }

        @Override protected void layoutChildren() {
            draw(getWidth(), getHeight());
        }
    };
    private final Label mine = new Label(), other = new Label();
    private final HBox words = new HBox(10, mine, other);
    private final Tooltip note = new Tooltip();
    private final ContextMenu menu = new ContextMenu();
    private List<DepotCourse.Point> points = List.of();

    public CourseView() {
        super(1);
        setId("depot-course");
        for (Polyline line : List.of(index, depot)) line.setManaged(false);
        zero.setManaged(false);
        depot.getStyleClass().add("course-line");
        index.getStyleClass().add("course-index");
        zero.getStyleClass().add("course-zero");
        picture.setMinSize(40, 16);
        picture.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(picture, Priority.ALWAYS);
        mine.setId("depot-course-own");
        other.setId("depot-course-index");
        for (Label label : List.of(mine, other)) label.getStyleClass().add("caption");
        words.setAlignment(Pos.CENTER_RIGHT);
        words.setMinWidth(0);
        getChildren().addAll(picture, words);
        managedProperty().bind(visibleProperty());
        setVisible(false);
        Tooltip.install(this, note);
        setOnContextMenuRequested(event -> {
            if (!menu.getItems().isEmpty()) menu.show(this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    /** Lets the user choose what to compare with, by right-click. */
    public void choices(List<DepotDesk.Index> all, DepotDesk.Index chosen, Consumer<DepotDesk.Index> choose) {
        ToggleGroup group = new ToggleGroup();
        menu.getItems().setAll(all.stream().map(one -> {
            RadioMenuItem item = new RadioMenuItem("Mit " + one.name() + " vergleichen");
            item.setToggleGroup(group);
            item.setSelected(one.equals(chosen));
            item.setOnAction(event -> choose.accept(one));
            return item;
        }).toList());
    }

    /** Two days are needed for a line. @param about what the depot's line contains, for the tooltip */
    public void show(List<DepotCourse.Point> course, String indexName, String about) {
        setVisible(course.size() > 1);
        if (course.size() < 2 || course.equals(points)) return;
        points = course;
        DepotCourse.Point last = course.getLast();
        mine.setText("Depot " + percent(last.depot()));
        other.setText(last.index() == null ? "" : indexName + " " + percent(last.index()));
        other.setVisible(last.index() != null);
        StyleSwitch.move(mine, last.depot() > 0 ? 1 : last.depot() < 0 ? -1 : 0);
        StyleSwitch.choose(this, last.depot() >= 0 ? "up" : "down", "up", "down");
        LocalDate first = course.getFirst().day();
        double ahead = last.index() == null ? 0 : last.depot() - last.index();
        note.setText("Seit " + DAY.format(first) + ". " + about + (last.index() == null ? "" : "\nDu liegst " + percent(Math.abs(ahead)).substring(1).replace(" %", " Prozentpunkte")
                + (ahead >= 0 ? " vor dem " : " hinter dem ") + indexName + ".") + "\nRechtsklick: mit einem anderen Index vergleichen.");
        picture.requestLayout();
    }

    static String percent(double value) {
        return String.format(Locale.GERMANY, "%+.1f %%", value).replace('-', '−');
    }

    private void draw(double width, double height) {
        if (points.size() < 2 || width <= 0 || height <= 0) return;
        double low = 0, high = 0;
        for (DepotCourse.Point point : points) {
            low = Math.min(low, Math.min(point.depot(), point.index() == null ? 0 : point.index()));
            high = Math.max(high, Math.max(point.depot(), point.index() == null ? 0 : point.index()));
        }
        double from = low, scale = high > low ? (height - 4) / (high - low) : 0;
        long begin = points.getFirst().day().toEpochDay(), days = Math.max(1, points.getLast().day().toEpochDay() - begin);
        draw(depot, DepotCourse.Point::depot, begin, days, width, height, from, scale);
        draw(index, DepotCourse.Point::index, begin, days, width, height, from, scale);
        double y = Math.floor(height - 2 + from * scale) + 0.5;
        zero.setStartX(0);
        zero.setEndX(width);
        zero.setStartY(y);
        zero.setEndY(y);
    }

    private void draw(Polyline line, Function<DepotCourse.Point, Double> value, long begin, long days, double width, double height, double low, double scale) {
        line.getPoints().clear();
        for (DepotCourse.Point point : points) {
            Double level = value.apply(point);
            if (level != null) line.getPoints().addAll((point.day().toEpochDay() - begin) * width / days, height - 2 - (level - low) * scale);
        }
    }
}
