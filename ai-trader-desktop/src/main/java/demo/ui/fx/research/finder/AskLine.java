package demo.ui.fx.research.finder;

import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

import static demo.ui.fx.research.finder.ChartParts.line;
import static demo.ui.fx.research.finder.ChartParts.text;

/**
 * One value of a "what if" as a line with a handle, e.g. the day. The places that mean something are named below it and
 * hold the handle a little; between them the value itself stands below the handle. Places run from 0 to 1; what they
 * mean is up to the owner.
 */
final class AskLine extends Region {
    private static final double TRACK = 8, SIDE = 6, HOLD = 5, GAP = 4, KEY_STEP = 0.02;

    /** A place with a name: "heute", "Ziel". */
    record Stop(double at, String name) {
    }

    private final Label caption = new Label();
    private final Line track = new Line(), gone = new Line();
    private final Circle handle = new Circle(5.5);
    private final Label value = text("asked-value");
    private final List<Label> names = new ArrayList<>();
    private final List<Line> ticks = new ArrayList<>();
    private final Tooltip tip = new Tooltip();
    private final String name, explanation;
    private DoubleConsumer moved = place -> { };
    private List<Stop> stops = List.of();
    private double at;
    private boolean off;
    private double captionWidth;

    AskLine(String id, String name, String explanation) {
        this.name = name;
        this.explanation = explanation;
        setId(id);
        getStyleClass().add("ask-line");
        caption.setText(name);
        caption.getStyleClass().add("caption");
        caption.setManaged(false);
        track.getStyleClass().add("track");
        gone.getStyleClass().add("gone");
        handle.getStyleClass().add("handle");
        for (var shape : List.of(track, gone, handle)) {
            shape.setManaged(false);
            shape.setMouseTransparent(true);
        }
        getChildren().addAll(caption, track, gone, handle, value);
        setAccessibleRole(AccessibleRole.SLIDER);
        setFocusTraversable(true);
        tip.setWrapText(true);
        tip.setMaxWidth(340);
        Tooltip.install(this, tip);
        setMinSize(120, TRACK * 2 + ChartParts.TEXT - 2);
        setPrefSize(200, TRACK * 2 + ChartParts.TEXT - 2);
        setMaxSize(Double.MAX_VALUE, TRACK * 2 + ChartParts.TEXT - 2);
        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() != MouseButton.PRIMARY) return;
            requestFocus();
            to(event.getX());
            event.consume();
        });
        addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            if (event.isPrimaryButtonDown()) to(event.getX());
            event.consume();
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (off || event.getCode() != KeyCode.LEFT && event.getCode() != KeyCode.RIGHT) return;
            moved.accept(Math.max(0, Math.min(1, at + (event.getCode() == KeyCode.LEFT ? -KEY_STEP : KEY_STEP))));
            event.consume();
        });
        off("");
    }

    /** Told the place, from 0 to 1, whenever the user moves the handle; the owner answers with {@link #show}. */
    void setOnMoved(DoubleConsumer listener) {
        moved = listener;
    }

    /** So that the lines of several of them begin at the same place. */
    void align(double width) {
        captionWidth = width;
        requestLayout();
    }

    double captionWidth() {
        caption.applyCss();
        return Math.ceil(caption.prefWidth(-1));
    }

    /** @param text what is asked for in words, e.g. "14. März" */
    void show(List<Stop> places, double place, String text) {
        if (off) {
            off = false;
            getStyleClass().remove("off");
            setCursor(Cursor.HAND);
            tip.setText(explanation);
        }
        if (!stops.equals(places)) {
            stops = List.copyOf(places);
            while (names.size() < stops.size()) {
                Label label = text("tick");
                names.add(label);
                Line tick = new Line();
                tick.getStyleClass().add("tick-mark");
                tick.setManaged(false);
                tick.setMouseTransparent(true);
                ticks.add(tick);
                getChildren().add(getChildren().indexOf(gone), tick);
                getChildren().add(getChildren().indexOf(value), label);
            }
        }
        at = place;
        value.setText(text);
        setAccessibleText(name + ": " + text);
        requestLayout();
    }

    /** Greyed out, because it changes nothing for what is shown. */
    void off(String reason) {
        off = true;
        stops = List.of();
        value.setText("");
        if (!getStyleClass().contains("off")) getStyleClass().add("off");
        setCursor(Cursor.DEFAULT);
        tip.setText(reason);
        setAccessibleText(name + ": " + reason);
        requestLayout();
    }

    private double from() {
        return Math.max(captionWidth, captionWidth()) + 8 + SIDE;
    }

    private double to() {
        return Math.max(from() + 20, getWidth() - SIDE - 1);
    }

    private double x(double place) {
        return from() + place * (to() - from());
    }

    private void to(double x) {
        if (off) return;
        double place = Math.max(0, Math.min(1, (x - from()) / (to() - from())));
        for (Stop stop : stops) if (Math.abs(x(stop.at()) - x) <= HOLD) place = stop.at();
        moved.accept(place);
    }

    @Override protected void layoutChildren() {
        caption.resizeRelocate(0, 0, captionWidth(), TRACK * 2);
        line(track, from(), TRACK, to(), TRACK);
        gone.setVisible(!off);
        handle.setVisible(!off);
        value.setVisible(!off);
        for (int i = 0; i < names.size(); i++) {
            names.get(i).setVisible(i < stops.size());
            ticks.get(i).setVisible(i < stops.size());
        }
        if (off) return;
        line(gone, from(), TRACK, x(at), TRACK);
        handle.setCenterX(x(at));
        handle.setCenterY(Math.floor(TRACK) + 0.5);
        double low = TRACK + 6;
        value.applyCss();
        double wide = Math.ceil(value.prefWidth(-1)), begin = Math.max(from() - SIDE, Math.min(getWidth() - wide, x(at) - wide / 2));
        value.resizeRelocate(Math.round(begin), low, wide, ChartParts.TEXT);
        double free = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < stops.size(); i++) {
            Stop stop = stops.get(i);
            Label label = names.get(i);
            label.setText(stop.name());
            label.applyCss();
            double room = Math.ceil(label.prefWidth(-1)), x = Math.max(from() - SIDE, Math.min(getWidth() - room, x(stop.at()) - room / 2));
            // What is asked for stands in front of the names of the places.
            boolean covered = x < begin + wide + GAP && x + room > begin - GAP || x < free + GAP;
            label.setVisible(!covered);
            if (!covered) free = x + room;
            label.resizeRelocate(Math.round(x), low, room, ChartParts.TEXT);
            line(ticks.get(i), x(stop.at()), TRACK - 3, x(stop.at()), TRACK + 3);
        }
    }

    // ── For tests ───────────────────────────────────────────────

    /** Where a place of the line is. */
    javafx.geometry.Point2D point(double place) {
        return new javafx.geometry.Point2D(x(place), TRACK);
    }

    String words() {
        return value.getText();
    }

    boolean isOff() {
        return off;
    }

    String reason() {
        return tip.getText();
    }
}
