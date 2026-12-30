package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.Watched;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.TextWidths;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.time.ZoneId;

/**
 * One value in two lines, for a narrow window: its name and the reason to look at it, on the right its price and the change,
 * and the small line in between where there is room. The price is never cut; the name gives up what tells nothing.
 */
final class WatchLine extends Region {
    static final double HEIGHT = 42;
    private static final double SIDE = 9, GAP = 8, LINE_HEIGHT = 26;
    private static final double LINE_WIDTH = 58, WIDEST_LINE = 110;
    /** Below this width the small line takes room the words need. */
    private static final double LINE_FROM = 250;

    private final Label name = new Label();
    private final Label hint = new Label();
    private final Label price = new Label();
    private final Label change = new Label();
    private final Sparkline line = new Sparkline();
    private final ZoneId zone = ZoneId.systemDefault();
    private final ChangeListener<Watched> known = (observable, before, value) -> say(value);
    private final ChangeListener<WatchRow.Course> drawn = (observable, before, course) -> draw(course);
    private final ChangeListener<Number> ticked = (observable, before, tick) -> light(tick.intValue());
    private WatchRow row;
    private String wholeName = "";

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
        getChildren().addAll(name, hint, line, price, change);
        setMinSize(0, HEIGHT);
        setPrefHeight(HEIGHT);
    }

    /** The row to show; null for an empty cell. */
    void show(WatchRow next) {
        if (next == row) return;
        if (row != null) {
            row.valueProperty().removeListener(known);
            row.courseProperty().removeListener(drawn);
            row.tickProperty().removeListener(ticked);
        }
        row = next;
        if (row == null) return;
        row.valueProperty().addListener(known);
        row.courseProperty().addListener(drawn);
        row.tickProperty().addListener(ticked);
        say(row.value());
        draw(row.courseProperty().get());
        light(row.tickProperty().get());
    }

    private void say(Watched value) {
        wholeName = value.entry().instrumentName();
        HintLook.put(hint, value.hint().orElse(null));
        hint.setVisible(value.hint().isPresent());
        BigDecimal last = value.last().orElse(null);
        price.setText(QuoteFormat.format(QuoteColumn.LAST, last, zone));
        BigDecimal percent = value.change().orElse(null);
        change.setText(percent == null ? "" : QuoteFormat.format(QuoteColumn.CHANGE_PERCENT, percent, zone) + " %");
        change.getStyleClass().removeAll("price-up", "price-down");
        int direction = QuoteFormat.direction(percent);
        if (direction != 0) change.getStyleClass().add(direction > 0 ? "price-up" : "price-down");
        requestLayout();
    }

    private void draw(WatchRow.Course course) {
        if (course == null) line.clear();
        else line.show(course.places(), course.prices(), course.reference());
    }

    private void light(int tick) {
        price.getStyleClass().removeAll("tick-up", "tick-down");
        if (tick != 0) price.getStyleClass().add(tick > 0 ? "tick-up" : "tick-down");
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
        double top = Math.floor((height - 2 * 17) / 2);
        price.resizeRelocate(edge, top, right, 17);
        change.resizeRelocate(edge, top + 17, right, 17);

        boolean drawn = width >= LINE_FROM;
        double lineWidth = drawn ? Math.min(WIDEST_LINE, LINE_WIDTH + Math.max(0, width - 300) * 0.35) : 0;
        double words = edge - GAP - SIDE - (drawn ? lineWidth + GAP : 0);
        line.setVisible(drawn);
        if (drawn) line.resizeRelocate(edge - GAP - lineWidth, Math.floor((height - LINE_HEIGHT) / 2), lineWidth, LINE_HEIGHT);

        double icon = 4;
        String text = ShortName.of(wholeName, words, part -> TextWidths.of(part, name.getFont()) + icon);
        if (!text.equals(name.getText())) name.setText(text);
        // Without a hint the name stands in the middle, so an empty line does not look like a missing word.
        boolean alone = !hint.isVisible();
        name.resizeRelocate(SIDE, alone ? Math.floor((height - 17) / 2) : top, Math.max(0, words), 17);
        hint.resizeRelocate(SIDE, top + 17, Math.max(0, Math.min(words, Math.ceil(hint.prefWidth(-1)))), 17);
    }
}
