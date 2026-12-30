package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.domain.replay.OfferCourse;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import com.aresstack.aitrader.domain.replay.ReplayWords;
import com.aresstack.aitrader.domain.replay.SeenWarrant;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Polyline;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What became of the warrants, day by day: a line for each from the day of the purchase on. The one the user took stands
 * out, the others are what it is measured against; every line is named where it ends, with what it has made so far. The
 * scale only knows the days that were shown, so it gives nothing away. With the mouse on a day the names tell the figures
 * of that day.
 */
final class ReplayRace extends Region {
    private static final double HIGH = 112, LOW = 88, LINE = 15, GAP = 8;
    /** So much is always in the picture above and below, in percent. */
    private static final double LEAST = 12;

    private record Runner(String name, List<Double> percents, Polyline line, Circle head, Label label) {
    }

    private final Region zero = new Region(), pointer = new Region();
    private final Label day = ReplaySide.label("caption");
    private final List<Runner> runners = new ArrayList<>();
    private List<OfferCourse> shown = List.of();
    private int days = 1;
    private int reached;
    private boolean low;
    /** The day under the mouse; -1 while it is elsewhere. */
    private int pointed = -1;

    ReplayRace() {
        getStyleClass().add("replay-race");
        zero.getStyleClass().add("zero");
        pointer.getStyleClass().add("pointer");
        setMinWidth(0);
        addEventHandler(MouseEvent.MOUSE_MOVED, event -> point((int) Math.round(event.getX() / Math.max(1, room()) * days)));
        addEventHandler(MouseEvent.MOUSE_EXITED, event -> point(-1));
    }

    /** @param reached the last day to be shown */
    void show(ReplaySnapshot seen, int reached) {
        if (shown != seen.reveal().offers()) {
            shown = seen.reveal().offers();
            days = seen.days();
            pointed = -1;
            runners.clear();
            // The user's own line lies above the others.
            for (OfferCourse course : shown) if (!course.id().equals(seen.chosen())) runners.add(runner(course, seen, false));
            for (OfferCourse course : shown) if (course.id().equals(seen.chosen())) runners.add(runner(course, seen, true));
            getChildren().setAll(zero, pointer);
            runners.forEach(runner -> getChildren().add(runner.line()));
            runners.forEach(runner -> getChildren().addAll(runner.head(), runner.label()));
            getChildren().add(day);
        }
        day(reached);
    }

    private static Runner runner(OfferCourse course, ReplaySnapshot seen, boolean own) {
        String name = seen.offers().stream().filter(offer -> offer.id().equals(course.id())).map(SeenWarrant::name).findFirst().orElse("");
        Polyline line = new Polyline();
        Circle head = new Circle(own ? 4 : 3);
        Label label = ReplaySide.label(own ? "own-name" : "caption");
        label.setMinWidth(USE_PREF_SIZE);
        line.getStyleClass().add("line");
        head.getStyleClass().add("head");
        if (own) {
            line.getStyleClass().add("own");
            head.getStyleClass().add("own");
        }
        for (javafx.scene.Node node : List.of(line, head, label)) node.setMouseTransparent(true);
        return new Runner(name, course.percents(), line, head, label);
    }

    void day(int day) {
        reached = Math.max(0, Math.min(day, days));
        name();
    }

    private void point(int wanted) {
        int next = wanted < 0 ? -1 : Math.min(wanted, reached);
        if (next == pointed) return;
        pointed = next;
        name();
    }

    /** The day the names speak of: the one under the mouse, otherwise the last one shown. */
    private int told() {
        return pointed < 0 ? reached : pointed;
    }

    private void name() {
        for (Runner runner : runners) runner.label().setText(runner.name() + "  " + ReplayWords.signed(runner.percents().get(told())));
        day.setText("Tag " + told());
        requestLayout();
    }

    /** Width of the picture without the names. */
    private double room() {
        return Math.max(1, getWidth() - runners.stream().mapToDouble(runner -> Math.ceil(runner.label().prefWidth(-1))).max().orElse(0) - GAP);
    }

    /** Not so high where there is little room. */
    void setLow(boolean low) {
        if (this.low == low) return;
        this.low = low;
        requestLayout();
    }

    @Override protected double computePrefHeight(double width) {
        return low ? LOW : HIGH;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return 200;
    }

    @Override protected void layoutChildren() {
        if (runners.isEmpty()) return;
        int at = told();
        double low = -LEAST, high = LEAST;
        for (Runner runner : runners) {
            for (double percent : runner.percents().subList(0, reached + 1)) {
                low = Math.min(low, percent);
                high = Math.max(high, percent);
            }
        }
        double unit = (getHeight() - LINE) / (high - low), across = room() / days, middle = LINE / 2 + high * unit;
        zero.resizeRelocate(0, snapPositionY(middle), Math.ceil(room()), 1);
        for (Runner runner : runners) {
            List<Double> points = new ArrayList<>(2 * reached + 2);
            for (int i = 0; i <= reached; i++) {
                points.add(i * across);
                points.add(middle - runner.percents().get(i) * unit);
            }
            runner.line().getPoints().setAll(points);
            runner.head().setCenterX(at * across);
            runner.head().setCenterY(middle - runner.percents().get(at) * unit);
        }
        names(reached * across + GAP);
        pointer.setVisible(pointed >= 0);
        day.setVisible(pointed >= 0);
        if (pointed < 0) return;
        pointer.resizeRelocate(snapPositionX(pointed * across), 0, 1, getHeight());
        day.autosize();
        double beside = pointed * across + 5;
        day.relocate(snapPositionX(beside + day.getWidth() < room() ? beside : pointed * across - 4 - day.getWidth()), getHeight() - day.getHeight());
    }

    /** Each name at the height of its line, moved apart where two lines lie close together. */
    private void names(double x) {
        List<Runner> down = runners.stream().sorted(Comparator.comparingDouble(runner -> runner.head().getCenterY())).toList();
        double[] tops = new double[down.size()];
        double free = 0;
        for (int i = 0; i < tops.length; i++) {
            tops[i] = Math.max(free, down.get(i).head().getCenterY() - LINE / 2);
            free = tops[i] + LINE;
        }
        double most = getHeight();
        for (int i = tops.length - 1; i >= 0; i--) {
            tops[i] = Math.min(tops[i], most - LINE);
            most = tops[i];
        }
        for (int i = 0; i < tops.length; i++) {
            Label label = down.get(i).label();
            label.resizeRelocate(snapPositionX(x), snapPositionY(tops[i]), Math.ceil(label.prefWidth(-1)), LINE);
        }
    }
}
