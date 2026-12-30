package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayLine;
import demo.ui.fx.ui.Sparkline;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

/**
 * One line of a card: what leads it (a time, a word), what it is about with a note below, the course of the day, and at
 * the right the value above its change. Nothing is cut off: a text too long for one row takes a second one, and the note
 * makes room for it where the line is low. A long note takes a second row where a short text leaves it.
 */
final class LineView extends Lead {
    /** Between the columns. */
    private static final double GAP = 10;
    private static final double ROW_GAP = 1;

    private final Region mark = new Region();
    private final Label lead = label("lead");
    private final Label text = label("text");
    private final Label note = label("note");
    private final Sparkline course = new Sparkline();
    private final Label value = label("value");
    private final Label change = label("change");
    private double leadColumn;
    private double courseColumn;
    private double numberColumn;

    LineView(Host host) {
        super(host, "today-line");
        mark.getStyleClass().add("own-mark");
        mark.setMouseTransparent(true);
        text.setWrapText(true);
        note.setWrapText(true);
        getChildren().addAll(mark, lead, text, note, course, value, change);
    }

    @Override void update(TodayLine line) {
        text(lead, line.lead());
        text(text, line.text());
        text(note, line.note());
        text(value, line.value());
        text(change, line.change());
        colour(change, line.trend());
        // What is no price move stands beside the value, not above it in weight.
        change.getStyleClass().remove("plain");
        if (line.trend() == TodayLine.Trend.NONE) change.getStyleClass().add("plain");
        draw(course, line.course());
        getStyleClass().remove("past");
        if (line.past()) getStyleClass().add("past");
    }

    /** Marks a line about one of the user's own values where the others are not. */
    void own(boolean marked) {
        mark.setVisible(marked);
    }

    double leadWidth() {
        return width(lead);
    }

    double numberWidth() {
        return Math.max(width(value), width(change));
    }

    /** Whether there is a course to draw; the card decides whether it has room for it. */
    boolean drawn() {
        return line() != null && line().course() != null;
    }

    /** The columns are as wide as the widest line of the card needs them, so that they stand below each other. */
    void columns(double leads, double courses, double numbers) {
        if (leads == leadColumn && courses == courseColumn && numbers == numberColumn) return;
        leadColumn = leads;
        courseColumn = courses;
        numberColumn = numbers;
        requestLayout();
    }

    @Override protected void layoutChildren() {
        double width = getWidth();
        double height = getHeight();
        double left = PageFit.SIDE;
        double right = width - PageFit.SIDE;
        mark.resizeRelocate(3, 6, 3, Math.max(0, height - 12));

        double numbers = numberColumn;
        if (numbers > 0) {
            double top = stack(height, value, change);
            place(value, right - width(value), top);
            place(change, right - width(change), top + height(value) + (value.isVisible() ? ROW_GAP : 0));
            // A line without a number uses the place of the others' for its words.
            if (value.isVisible() || change.isVisible()) right -= numbers + GAP;
        }
        course.setVisible(courseColumn > 0 && drawn());
        if (courseColumn > 0) {
            double tall = Math.min(height - 12, 34);
            course.resizeRelocate(snapPositionX(right - courseColumn), snapPositionY((height - tall) / 2), courseColumn, tall);
            right -= courseColumn + GAP;
        }
        double start = left + (leadColumn > 0 ? leadColumn + GAP : 0);
        double room = Math.max(0, right - start);
        boolean two = width(text) > room;
        double one = height(text);
        double textHeight = !two ? one : Math.min(Math.ceil(text.prefHeight(room)), 2 * one);
        // Two rows of text leave no place for the note in a low line; it stands in the tooltip as well.
        double noteHeight = height(note);
        boolean noted = note.isVisible() && textHeight + ROW_GAP + noteHeight <= height - 3;
        if (noted && !two && width(note) > room && textHeight + ROW_GAP + 2 * noteHeight <= height - 3) noteHeight = Math.min(Math.ceil(note.prefHeight(room)), 2 * noteHeight);
        double block = textHeight + (noted ? ROW_GAP + noteHeight : 0);
        double top = snapPositionY((height - block) / 2);
        text.resizeRelocate(start, top, room, textHeight);
        note.setOpacity(noted ? 1 : 0);
        note.resizeRelocate(start, top + textHeight + ROW_GAP, room, noteHeight);
        // The lead stands on the first row of the text.
        lead.resizeRelocate(left, snapPositionY(top + (one - height(lead)) / 2), leadColumn, height(lead));
    }

    private double stack(double height, Label upper, Label lower) {
        double block = height(upper) + height(lower) + (upper.isVisible() && lower.isVisible() ? ROW_GAP : 0);
        return snapPositionY((height - block) / 2);
    }

    private void place(Label label, double x, double y) {
        label.resizeRelocate(snapPositionX(x), y, width(label), height(label));
    }
}
