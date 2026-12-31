package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishWay;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.alerts.AlertText;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.RangeBar;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TextWidths;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The cells of the table. The first one of a row, whichever column stands there, carries the box with the reasons to look at the
 * value, and only there its content moves to the right. The title of a group runs over the whole row.
 */
final class WatchCells {
    private final WatchActions actions;
    private final Map<QuoteColumn, SuppliedColumn> supplied;
    private final ZoneId zone = ZoneId.systemDefault();
    /** The column at the left edge, and the one in which the groups fold; null for none. */
    private TreeTableColumn<WatchRow, ?> first, folding;
    /** Whether the names have no column, so that the number has to say which value a row is about. */
    private boolean nameless;

    WatchCells(WatchActions actions, Map<QuoteColumn, SuppliedColumn> supplied) {
        this.actions = actions;
        this.supplied = supplied;
    }

    /** Other columns are on screen; true when the cells have to be drawn anew for that. */
    boolean arrange(TreeTableColumn<WatchRow, ?> first, TreeTableColumn<WatchRow, ?> folding, boolean nameless) {
        if (this.first == first && this.folding == folding && this.nameless == nameless) return false;
        this.first = first;
        this.folding = folding;
        this.nameless = nameless;
        return true;
    }

    TreeTableCell<WatchRow, WatchRow.Cell> of(QuoteColumn quote, TreeTableColumn<WatchRow, ?> column) {
        return switch (quote) {
            case NAME -> new NameCell(column);
            case LINE -> new LineCell(column);
            case YEAR_RANGE -> new RangeCell(column);
            case WISH -> new WishCell(column);
            case NOTE -> new NoteCell(column);
            default -> new QuoteCell(quote, column);
        };
    }

    /** What every cell has in common: it follows its row, and as the first one it carries the box. */
    private abstract class RowCell extends TreeTableCell<WatchRow, WatchRow.Cell> {
        private static final double GAP = 3;
        /** The column the cell was made for; a copy of the table, e.g. to read rows that are scrolled out, has columns of its own. */
        private final TreeTableColumn<WatchRow, ?> home;
        private final ChangeListener<Watched> known = (observable, before, value) -> say();
        private WatchRow row;
        private Node picture;
        private HintBox box;
        private HBox both;
        /** What keeps the cell within its column, while it is away. */
        private Node edge;

        private RowCell(TreeTableColumn<WatchRow, ?> home) {
            this.home = home;
        }

        /** Shows a value; not called for the title of a group. */
        abstract void draw(WatchRow row, WatchRow.Cell cell);

        /** Another row, or none: for what the cell follows by itself. */
        void turn(WatchRow before, WatchRow now) {
        }

        /** What an advisor reads here instead of the text on screen; null for just that. */
        String words(WatchRow row) {
            return null;
        }

        /** The box and the picture the cell has anyway, from left to right. */
        List<Node> beside(Node box, Node picture) {
            return List.of(box, picture);
        }

        /** Whether the picture of the cell runs from its left to its right edge, however much its own entries need. */
        boolean fills() {
            return false;
        }

        /** Whether the groups fold in this column, so that its cells leave room for an arrow. */
        final boolean folds() {
            return home == folding;
        }

        /** The picture of the cell itself, e.g. its star or its small line; null for none. */
        final void picture(Node next) {
            picture = next;
        }

        @Override protected final void updateItem(WatchRow.Cell item, boolean empty) {
            super.updateItem(item, empty);
            WatchRow shown = empty || getTableRow() == null ? null : getTableRow().getItem();
            WatchRow value = shown == null || shown.isHead() ? null : shown;
            if (value != row) {
                WatchRow before = row;
                if (before != null) before.valueProperty().removeListener(known);
                row = value;
                if (value != null && home == first) value.valueProperty().addListener(known);
                turn(before, value);
            }
            if (value != null) {
                draw(value, item);
            } else {
                setText(null);
                picture(shown != null && home == folding ? new Title(shown) : null);
            }
            say();
        }

        /** The reasons to look at the value have changed, or the row has. */
        private void say() {
            WatchRow leading = row != null && home == first ? row : null;
            if (box == null && leading != null && !leading.value().hints().isEmpty()) box = new HintBox(actions);
            if (box != null) box.show(leading);
            compose();
            String words = row == null ? null : words(row);
            boolean boxed = box != null && box.isManaged();
            // Whoever reads the row aloud also says what the box is there for.
            String text = words == null ? getText() : words;
            AdvisorMay.read(this, !boxed ? words : (text == null || text.isBlank() ? "" : text + " ") + "(" + box.words().lines().findFirst().orElse("") + ")");
        }

        final void compose() {
            boolean boxed = box != null && box.isManaged();
            Node next = picture;
            if (boxed) next = picture == null ? box : both();
            if (getGraphic() != next) setGraphic(next);
        }

        private Node both() {
            if (both == null) {
                both = new HBox(GAP);
                both.setAlignment(Pos.CENTER_LEFT);
                both.maxWidthProperty().bind(widthProperty().subtract(10));
            }
            List<Node> beside = beside(box, picture);
            if (!both.getChildren().equals(beside)) both.getChildren().setAll(beside);
            return both;
        }

        @Override protected void layoutChildren() {
            boolean over = getGraphic() instanceof Title;
            if (over && getClip() != null) {
                edge = getClip();
                setClip(null);
            } else if (!over && getClip() == null && edge != null) {
                setClip(edge);
            }
            super.layoutChildren();
            // Figures stand at the right edge of their column, the box always at the left one.
            if (getGraphic() == box && box != null && getAlignment().getHpos() == HPos.RIGHT) box.setLayoutX(snappedLeftInset());
            if (fills() && getGraphic() instanceof Region whole) {
                double left = snappedLeftInset();
                whole.resizeRelocate(left, whole.getLayoutY(), Math.max(0, getWidth() - left - snappedRightInset()), whole.getHeight());
            }
        }
    }

    /** The title of a group begins in its column and runs on over the others, which are empty in its row. */
    private static final class Title extends Region {
        private final Label text;

        private Title(WatchRow head) {
            text = new Label(head.headline());
            text.getStyleClass().add("watch-title");
            getChildren().add(text);
        }

        /** No column gets wider for it. */
        @Override protected double computePrefWidth(double height) {
            return 0;
        }

        @Override protected double computePrefHeight(double width) {
            return text.prefHeight(-1);
        }

        @Override protected void layoutChildren() {
            double room = getParent() instanceof TreeTableCell<?, ?> cell && cell.getTableRow() != null
                    ? cell.getTableRow().getWidth() - cell.getLayoutX() - getLayoutX() - 4 : getWidth();
            text.resizeRelocate(0, 0, Math.min(Math.ceil(text.prefWidth(-1)), Math.max(0, room)), getHeight());
        }
    }

    /** The name of the value. A narrow column gets a short form, never a name that ends in dots. */
    private final class NameCell extends RowCell {
        private static final String STARRED = "starred-member";
        private final RowStar star = new RowStar(actions);
        private final ChangeListener<WatchRow.Star> starred = (observable, before, now) -> {
            starred(now != null);
            compose();
        };
        private String whole = "";

        private NameCell(TreeTableColumn<WatchRow, ?> home) {
            super(home);
        }

        @Override void turn(WatchRow before, WatchRow now) {
            if (before != null) before.starProperty().removeListener(starred);
            if (now != null) now.starProperty().addListener(starred);
            star.show(now);
            if (now != null) return;
            starred(false);
            whole = "";
        }

        /** In a group the stars stand where its title has the arrow, so the names keep that room. */
        private void starred(boolean on) {
            picture(on ? star : null);
            StyleSwitch.set(this, STARRED, on && folds());
        }

        @Override void draw(WatchRow row, WatchRow.Cell cell) {
            starred(row.starProperty().get() != null);
            whole = row.entry().instrumentName();
            setText(whole);
        }

        @Override String words(WatchRow row) {
            return whole;
        }

        /** The stars stand below each other, whether a row has a box or not. */
        @Override List<Node> beside(Node box, Node picture) {
            return List.of(picture, box);
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            Node text = whole.isEmpty() ? null : lookup(".text");
            if (text == null) return;
            // Where the text begins tells how far a member of a group, or a value with a box, is indented.
            double room = getWidth() - snappedRightInset() - text.getBoundsInParent().getMinX() - 1;
            String fitting = ShortName.of(whole, room, part -> TextWidths.of(part, getFont()) + 1);
            if (fitting.equals(getText())) return;
            setText(fitting);
            super.layoutChildren();
        }
    }

    private final class QuoteCell extends RowCell {
        private final QuoteColumn quote;

        private QuoteCell(QuoteColumn quote, TreeTableColumn<WatchRow, ?> home) {
            super(home);
            this.quote = quote;
        }

        @Override void turn(WatchRow before, WatchRow now) {
            if (now == null) look(List.of(), WatchRow.Light.OUT);
        }

        /** What stands out about the value, and whether its price has just come. */
        private void look(List<String> marks, WatchRow.Light light) {
            StyleSwitch.choose(this, marks, "quote-missing", "price-up", "price-down");
            light.on(this);
        }

        @Override void draw(WatchRow row, WatchRow.Cell item) {
            Object raw = item == null ? null : item.raw();
            look(marks(raw), item == null ? WatchRow.Light.OUT : item.light());
            SuppliedColumn supplier = supplied.get(quote);
            if (supplier != null) {
                setGraphic(null);
                supplier.show(this, row.entry(), raw);
                picture(getGraphic());
                return;
            }
            // Most values have no date at all; a dash for each of them would only be noise.
            if (quote.kind() == QuoteColumn.Kind.DATE) {
                setText(raw instanceof NextDate next ? next.text() : null);
                return;
            }
            if (raw == null && nameless && quote.names()) {
                setText(otherwise(quote, row.entry()));
                return;
            }
            setText(QuoteFormat.format(quote, raw, zone, row.value().now().toLocalDate()));
        }

        /** Dates and what a supplier shows have their own look, and a number that is missing gives way to another one. */
        private List<String> marks(Object raw) {
            if (quote.kind() == QuoteColumn.Kind.DATE || supplied.get(quote) != null) return List.of();
            if (raw == null) return nameless && quote.names() ? List.of() : List.of("quote-missing");
            int direction = quote.kind() == QuoteColumn.Kind.CHANGE ? QuoteFormat.direction(raw) : 0;
            return direction == 0 ? List.of() : List.of(direction > 0 ? "price-up" : "price-down");
        }
    }

    /** What to call a value that does not have this number while its name has no column: by the other number, or by its name after all. */
    static String otherwise(QuoteColumn number, WatchlistEntry entry) {
        String other = number == QuoteColumn.WKN ? entry.isin() : entry.wkn();
        return other.isEmpty() ? entry.instrumentName() : other;
    }

    /** The small line; it follows its row by itself, because a line has no value to compare. */
    private final class LineCell extends RowCell {
        private final Sparkline line = new Sparkline();
        private final ChangeListener<WatchRow.Course> drawn = (observable, before, course) -> draw(course);

        private LineCell(TreeTableColumn<WatchRow, ?> home) {
            super(home);
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            line.setPrefSize(64, 16);
            line.maxWidthProperty().bind(widthProperty().subtract(10));
        }

        @Override void turn(WatchRow before, WatchRow now) {
            if (before != null) before.courseProperty().removeListener(drawn);
            if (now != null) now.courseProperty().addListener(drawn);
        }

        @Override void draw(WatchRow row, WatchRow.Cell cell) {
            picture(line);
            draw(row.courseProperty().get());
        }

        private void draw(WatchRow.Course course) {
            if (course == null) line.clear();
            else line.show(course.places(), course.prices(), course.reference());
        }
    }

    /** Where the price stands between the low and the high of the last 52 weeks. */
    private final class RangeCell extends RowCell {
        private final RangeBar bar = new RangeBar();

        private RangeCell(TreeTableColumn<WatchRow, ?> home) {
            super(home);
            bar.setPrefWidth(64);
        }

        @Override void turn(WatchRow before, WatchRow now) {
            if (now == null) setAccessibleText(null);
        }

        @Override void draw(WatchRow row, WatchRow.Cell cell) {
            BigDecimal place = cell == null || !(cell.raw() instanceof BigDecimal position) ? null : position;
            picture(place == null ? null : bar);
            setAccessibleText(place == null ? null : yearText(row.value()));
            if (place != null) bar.set(0, place.doubleValue(), 100);
        }
    }

    /** What the user has written down himself: a click into the cell opens the slip, and an empty one shows a pen under the mouse. */
    private abstract class OwnCell extends RowCell {
        /** Stands in the empty cell. */
        final Node pen = NoteSlip.pen();

        /** @param price whether it is the price he waits for, not the note */
        private OwnCell(TreeTableColumn<WatchRow, ?> home, boolean price) {
            super(home);
            getStyleClass().add("own-cell");
            // The card of the row says all of it, so nothing here needs a tooltip of its own.
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            Confidential.mark(this);
            addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
                if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 1 || !event.isStillSincePress()) return;
                // With one of these keys the click marks rows.
                if (event.isControlDown() || event.isShiftDown() || event.isShortcutDown()) return;
                WatchRow row = getTableRow() == null ? null : getTableRow().getItem();
                if (row != null && !row.isHead()) actions.note(row, this, price);
            });
        }

        @Override boolean fills() {
            return true;
        }

        @Override void turn(WatchRow before, WatchRow now) {
            setCursor(now == null ? null : Cursor.TEXT);
            if (now == null) setAccessibleText(null);
        }
    }

    /** The price the user waits for, before it how far it still is, and behind it the bell for an alarm on it. */
    private final class WishCell extends OwnCell {
        private static final PseudoClass THERE = PseudoClass.getPseudoClass("there");
        private final WishBell bell = new WishBell(actions);
        private final Label way = new Label();
        private final Label price = new Label();
        private final HBox line;

        private WishCell(TreeTableColumn<WatchRow, ?> home) {
            super(home, true);
            way.getStyleClass().add("wish-way");
            way.setMinWidth(Region.USE_PREF_SIZE);
            price.setMinWidth(Region.USE_PREF_SIZE);
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            // Its place stays free where there is none, so that all prices end at the same edge.
            bell.setManaged(actions.alarming());
            line = new HBox(6, gap, way, price, bell);
            line.setAlignment(Pos.CENTER_RIGHT);
            HBox.setHgrow(line, Priority.ALWAYS);
        }

        @Override void draw(WatchRow row, WatchRow.Cell cell) {
            picture(line);
            WishWay wish = cell != null && cell.raw() instanceof WishWay wanted ? wanted : null;
            // A price in the money of another venue says which money it is.
            boolean foreign = wish != null && !wish.wish().in(row.entry().listing().currency());
            bell.show(row, foreign || !actions.alarming() ? null : wish);
            way.setText(wish == null ? "" : wish.brief());
            way.pseudoClassStateChanged(THERE, wish != null && wish.there());
            price.setText(wish == null ? "" : foreign ? wish.wish().text() : AlertText.price(wish.wish().price()));
            price.setGraphic(wish == null ? pen : null);
            setAccessibleText(words(row));
        }

        @Override String words(WatchRow row) {
            return row.value().wish().map(WatchCells::wishText).orElse("");
        }

        @Override protected void layoutChildren() {
            // In a column the user has made that narrow, half a distance would be a wrong one.
            way.setVisible(getWidth() - snappedLeftInset() - snappedRightInset() >= line.prefWidth(-1) - 1);
            super.layoutChildren();
        }
    }

    /** The note in one line, as much of it as fits. */
    private final class NoteCell extends OwnCell {
        private final Label text = new Label();

        private NoteCell(TreeTableColumn<WatchRow, ?> home) {
            super(home, false);
            text.setMinWidth(0);
            text.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(text, Priority.ALWAYS);
        }

        @Override void draw(WatchRow row, WatchRow.Cell cell) {
            picture(text);
            String note = NoteSlip.line(row.value().own());
            text.setText(note);
            text.setGraphic(note.isEmpty() ? pen : null);
            setAccessibleText(words(row));
        }

        @Override String words(WatchRow row) {
            return row.value().own().note();
        }
    }

    /** E.g. "38,50 €, 8,3 % tiefer, mit Alarm". */
    static String wishText(WishWay wish) {
        return wish.wish().text() + (wish.words().isEmpty() ? "" : ", " + wish.words()) + (wish.alarm() ? ", mit Alarm" : "");
    }

    /** E.g. "12 % unter dem Hoch, 45 % über dem Tief der letzten 52 Wochen". */
    static String yearText(Watched value) {
        PriceRange year = value.year().orElse(null);
        BigDecimal last = value.last().orElse(value.figures() == null ? null : value.figures().newest().close());
        if (year == null || last == null) return "";
        return BriefingText.percent(year.belowHigh(last)) + " unter dem Hoch, " + BriefingText.percent(year.aboveLow(last)) + " über dem Tief der letzten 52 Wochen";
    }
}
