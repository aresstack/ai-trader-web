package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TextWidths;
import javafx.beans.value.ChangeListener;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.time.ZoneId;

/**
 * One value in two lines, for a narrow window: its name and the reason to look at it, or what the user has noted down about it,
 * on the right its price and the change, and the small line in between. The price is never cut, the name gives up what tells least, and where the window is so
 * narrow that the line would stand in the way of the reason, it moves up beside the name.
 */
final class WatchLine extends Region {
    private static final double SIDE = 9, GAP = 8, TEXT = 17;
    /** What the two lines need; how high the row is stands in the style sheet, and the room above and below is even. */
    private static final double HEIGHT = 2 * TEXT;
    private static final double LINE_WIDTH = 46, WIDEST_LINE = 120, LINE_HEIGHT = 26;
    /** Below the first width there is no room for a line at all, from the second one on it may be as high as both rows. */
    private static final double LINE_FROM = 200, HIGH_FROM = 310;

    private final RowStar star;
    private final Label name = new Label();
    private final Label hint = new Label();
    /** Takes the place of the hint, see {@link #say}. */
    private final Label note = new Label();
    private final Label price = new Label();
    private final Label change = new Label();
    private final Sparkline line = new Sparkline();
    private final ZoneId zone = ZoneId.systemDefault();
    private final ChangeListener<Watched> known = (observable, before, value) -> say(value);
    private final ChangeListener<WatchRow.Course> drawn = (observable, before, course) -> draw(course);
    private final ChangeListener<WatchRow.Light> lit = (observable, before, light) -> light.on(price);
    private WatchRow row;
    private String wholeName = "";
    /** Whether there is a course to draw; without one the name has the place to itself. */
    private boolean course;

    WatchLine(WatchActions actions) {
        getStyleClass().add("watch-line");
        name.getStyleClass().add("watch-name");
        hint.getStyleClass().add(HintLook.STYLE);
        price.getStyleClass().add("watch-price");
        change.getStyleClass().add("watch-change");
        // A hint that does not fit loses its end, never its beginning; the whole sentence stands in the preview.
        hint.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setTextOverrun(OverrunStyle.CLIP);
        HintLook.follow(hint, chosen -> actions.follow(row, chosen));
        note.getStyleClass().addAll(HintLook.STYLE, "watch-note");
        note.setGraphic(NoteSlip.pen());
        note.setCursor(Cursor.TEXT);
        Confidential.mark(note);
        note.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 1 || !event.isStillSincePress() || row == null) return;
            if (!event.isControlDown() && !event.isShiftDown() && !event.isShortcutDown()) actions.note(row, this, false);
        });
        star = new RowStar(actions);
        getChildren().addAll(star, name, hint, note, line, price, change);
        setMinSize(0, HEIGHT);
        setPrefHeight(HEIGHT);
    }

    /** The row to show; null for an empty cell. */
    void show(WatchRow next) {
        if (next == row) return;
        if (row != null) {
            row.valueProperty().removeListener(known);
            row.courseProperty().removeListener(drawn);
            row.lightProperty().removeListener(lit);
        }
        row = next;
        star.show(row);
        if (row == null) return;
        row.valueProperty().addListener(known);
        row.courseProperty().addListener(drawn);
        row.lightProperty().addListener(lit);
        say(row.value());
        draw(row.courseProperty().get());
        row.lightProperty().get().on(price);
    }

    private void say(Watched value) {
        wholeName = value.entry().instrumentName();
        AdvisorMay.read(name, wholeName);
        WatchHint first = value.hint().orElse(null);
        // The user's own words tell him more than what is only good to know.
        boolean noted = !value.own().note().isEmpty() && (first == null || first.rank() < WatchHint.SOON);
        note.setText(noted ? NoteSlip.line(value.own()) : "");
        note.setVisible(noted);
        HintLook.put(hint, noted ? null : first);
        hint.setVisible(!noted && first != null);
        BigDecimal last = value.last().orElse(null);
        price.setText(QuoteFormat.format(QuoteColumn.LAST, last, zone));
        BigDecimal percent = value.change().orElse(null);
        change.setText(percent == null ? "" : QuoteFormat.format(QuoteColumn.CHANGE_PERCENT, percent, zone) + " %");
        StyleSwitch.move(change, QuoteFormat.direction(percent));
        requestLayout();
    }

    private void draw(WatchRow.Course shown) {
        if (shown == null) line.clear();
        else line.show(shown.places(), shown.prices(), shown.reference());
        course = shown != null;
        requestLayout();
    }

    @Override protected double computePrefHeight(double width) {
        return HEIGHT;
    }

    @Override protected double computePrefWidth(double height) {
        return 200;
    }

    @Override protected void layoutChildren() {
        double width = getWidth();
        double height = getHeight();
        double right = Math.ceil(Math.max(price.prefWidth(-1), change.prefWidth(-1)));
        double edge = width - SIDE - right;
        double top = Math.floor((height - 2 * TEXT) / 2);
        price.resizeRelocate(edge, top, right, TEXT);
        change.resizeRelocate(edge, top + TEXT, right, TEXT);

        // With nothing to say below it the name stands in the middle, so an empty line does not look like a missing word.
        boolean alone = !hint.isVisible() && !note.isVisible();
        double first = alone ? Math.floor((height - TEXT) / 2) : top;
        double begin = SIDE;
        if (star.isManaged()) {
            star.resizeRelocate(SIDE - 4, first + Math.floor((TEXT - RowStar.SIZE) / 2), RowStar.SIZE, RowStar.SIZE);
            begin += RowStar.SIZE - 2;
        }
        double whole = Math.max(0, edge - GAP - begin);
        boolean drawn = course && width >= LINE_FROM;
        boolean high = width >= HIGH_FROM;
        double lineWidth = drawn ? Math.min(WIDEST_LINE, LINE_WIDTH + Math.max(0, width - 260) * 0.4) : 0;
        double beside = drawn ? Math.max(0, whole - lineWidth - GAP) : whole;
        line.setVisible(drawn);
        if (drawn) line.resizeRelocate(edge - GAP - lineWidth, high ? Math.floor((height - LINE_HEIGHT) / 2) : first, lineWidth, high ? LINE_HEIGHT : TEXT);

        String text = ShortName.of(wholeName, beside, part -> TextWidths.of(part, name.getFont()) + 4);
        if (!text.equals(name.getText())) name.setText(text);
        name.resizeRelocate(begin, first, beside, TEXT);
        double room = high ? beside : whole;
        for (Label second : new Label[]{hint, note}) second.resizeRelocate(begin, top + TEXT, Math.min(room, Math.ceil(second.prefWidth(-1))), TEXT);
    }
}
