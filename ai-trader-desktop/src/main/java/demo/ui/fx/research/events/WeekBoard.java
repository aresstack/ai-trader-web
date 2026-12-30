package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.DaySlot;
import com.aresstack.aitrader.application.events.GermanMoment;
import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A trading week at a glance: the days side by side and in every day what comes before New York opens, while it
 * trades and after it has closed, so the same part of the evening stands in one line across the week. As many dates
 * are shown as the window has room for, the important ones first; the rest is one click away. In a narrow window the
 * days stand below each other instead.
 */
final class WeekBoard extends Region {
    /** Narrower than this a name would break after every syllable. */
    static final double NARROWEST_DAY = 124;
    private static final double GAP = 3, PAD = 5, HEAD_GAP = 4, MORE = 20, BAND = 21, STACKED_COLUMN = 210;
    /** So many tiles are made per part of a day at first; whoever wants more opens it, up to a number a person still reads. */
    private static final int MOST = 12, OPENED = 40;
    /** The same while the days stand below each other: there the window is scrolled anyway. */
    private static final int STACKED = 4;

    /** @param items everything due then, of which the first ones have tiles */
    private record Cell(LocalDate day, DaySlot slot, List<CalendarItem> items, List<EventTile> tiles, Hyperlink more) {
        String key() {
            return day + " " + slot;
        }

        int count() {
            return items.size();
        }
    }

    private record Row(DaySlot slot, Label band, List<Cell> cells) {
    }

    /** The name of a day, its date and what the exchanges do on it. */
    private record Head(LocalDate day, VBox box, Label name, Label date, Label exchange, Region column) {
        /** Width of the name with the date beside it. */
        double width() {
            return box.snappedLeftInset() + name.prefWidth(-1) + 8 + date.prefWidth(-1) + box.snappedRightInset();
        }

        /** @param dateBeside the date stands in the line of the name; @param all what the exchanges do as well */
        void arrange(boolean dateBeside, boolean all) {
            String wanted = dateBeside + " " + all;
            if (wanted.equals(box.getUserData())) return;
            box.setUserData(wanted);
            HBox line = new HBox(8, name);
            line.setAlignment(Pos.BASELINE_LEFT);
            box.getChildren().setAll(line);
            (dateBeside ? line : box).getChildren().add(date);
            if (exchange != null) (all ? line : box).getChildren().add(exchange);
        }
    }

    private final Function<CalendarItem, EventTile> tiles;
    private final BiConsumer<LocalDate, DaySlot> onMore;
    private final Map<String, EventTile> shown = new LinkedHashMap<>();
    private List<Head> heads = List.of();
    private List<Row> rows = List.of();
    private EventPage page;
    /** Parts of days the user has opened with "+ 5 weitere". */
    private final Set<String> opened = new HashSet<>();
    private double room;
    private String chosen = "";
    /** Whether the days stand below each other now. */
    private boolean turned;
    private final Runnable onTurned;

    /**
     * @param tiles    makes the tile of an item
     * @param onMore   shows a part of a day that has more dates than anybody reads on a board
     * @param onTurned told when the days went from beside each other to below or back, so today can be brought into view
     */
    WeekBoard(Function<CalendarItem, EventTile> tiles, BiConsumer<LocalDate, DaySlot> onMore, Runnable onTurned) {
        this.tiles = tiles;
        this.onMore = onMore;
        this.onTurned = onTurned;
        getStyleClass().add("week-board");
    }

    void show(EventPage shownPage) {
        // Another week starts closed; the same one keeps what the user has opened.
        if (page == null || !page.from().equals(shownPage.from()) || page.selection() != shownPage.selection()) opened.clear();
        page = shownPage;
        List<Node> nodes = new ArrayList<>();
        List<Head> newHeads = new ArrayList<>();
        shown.clear();
        for (EventPage.Day day : page.days()) {
            Region column = new Region();
            column.getStyleClass().add("event-column");
            column.setMouseTransparent(true);
            if (day.day().equals(page.today())) column.getStyleClass().add("today");
            if (day.exchange().closed()) column.getStyleClass().add("closed");
            newHeads.add(head(day, page, column));
            nodes.add(column);
        }
        newHeads.forEach(head -> nodes.add(head.box()));
        List<Row> newRows = new ArrayList<>();
        for (DaySlot slot : DaySlot.values()) {
            List<Cell> cells = page.days().stream().map(day -> cell(day, slot)).toList();
            if (cells.stream().allMatch(cell -> cell.items().isEmpty())) continue;
            Label band = new Label(band(slot, page.days().get(0).day()));
            band.getStyleClass().add("event-band");
            newRows.add(new Row(slot, band, cells));
            nodes.add(band);
            for (Cell cell : cells) {
                nodes.addAll(cell.tiles());
                nodes.add(cell.more());
            }
        }
        heads = newHeads;
        rows = newRows;
        getChildren().setAll(nodes);
        // The sizes of the letters are needed to break the names, and they come from the style sheet.
        if (getScene() != null) applyCss();
        setWidth(getWidth());
        choose(chosen);
        requestLayout();
    }

    private Cell cell(EventPage.Day day, DaySlot slot) {
        List<CalendarItem> items = day.items().stream().filter(item -> item.moment().slot() == slot).toList();
        List<EventTile> made = items.stream().limit(opened.contains(day.day() + " " + slot) ? OPENED : MOST).map(tiles).toList();
        made.forEach(tile -> shown.put(tile.item().id(), tile));
        Hyperlink more = new Hyperlink();
        more.getStyleClass().add("event-more");
        more.setFocusTraversable(false);
        Cell cell = new Cell(day.day(), slot, items, made, more);
        more.setOnAction(event -> {
            more.setVisited(false);
            // Opened already, or far more than a board can hold: the list has them all.
            if (full(cell)) onMore.accept(day.day(), slot);
            else open(cell);
        });
        return cell;
    }

    private void open(Cell cell) {
        opened.add(cell.key());
        show(page);
    }

    /** How many dates a cell shows when every other one shows this many. */
    private int limit(Cell cell, int limit) {
        // The user's own values are the reason to look: none of them hides behind a number.
        return page.selection() == CalendarSelection.MINE || opened.contains(cell.key()) ? OPENED : limit;
    }

    private static Head head(EventPage.Day day, EventPage page, Region column) {
        boolean today = day.day().equals(page.today());
        Label name = new Label(day.day().getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN));
        name.getStyleClass().add("event-day-name");
        Label date = new Label((today ? "heute, " : "") + BriefingText.shortDay(day.day()));
        date.getStyleClass().add("event-day-date");
        Label exchange = null;
        if (!day.exchange().text().isEmpty()) {
            exchange = new Label(day.exchange().text());
            exchange.getStyleClass().add("event-day-exchange");
            exchange.setWrapText(true);
            exchange.setMinHeight(Region.USE_PREF_SIZE);
        }
        VBox box = new VBox();
        String more = closed(day);
        if (!more.isEmpty()) Tooltip.install(box, new Tooltip(more));
        box.getStyleClass().add("event-day");
        if (today) box.getStyleClass().add("today");
        else if (day.day().isBefore(page.today())) box.getStyleClass().add("past");
        Head head = new Head(day.day(), box, name, date, exchange, column);
        head.arrange(false, false);
        return head;
    }

    /** Why an exchange is closed, and which others are; empty on an ordinary day. */
    static String closed(EventPage.Day day) {
        String others = day.abroad().isEmpty() ? "" : (day.exchange().closed() ? "Auch geschlossen: " : "Geschlossen: ") + String.join(", ", day.abroad());
        return Stream.of(day.exchange().reason(), others).filter(line -> !line.isEmpty()).collect(Collectors.joining("\n"));
    }

    /** "Nach Schluss (ab 22:00 Uhr)"; for a few weeks a year New York opens and closes an hour earlier here. */
    static String band(DaySlot slot, LocalDate day) {
        String open = GermanMoment.clock(GermanMoment.open(day)), close = GermanMoment.clock(GermanMoment.close(day));
        return switch (slot) {
            case BEFORE_OPEN -> slot.label() + " (bis " + open + " Uhr)";
            case SESSION -> slot.label() + " (" + open + " bis " + close + " Uhr)";
            case AFTER_CLOSE -> slot.label() + " (ab " + close + " Uhr)";
            case UNTIMED -> slot.label();
        };
    }

    /** Height of the window the board tries to fill without scrolling. */
    void setRoom(double height) {
        if (Math.abs(height - room) < 1) return;
        room = height;
        requestLayout();
    }

    EventTile tile(String id) {
        return shown.get(id);
    }

    /** The tiles that can be seen, in the order of the days. */
    List<EventTile> visibleTiles() {
        return shown.values().stream().filter(Node::isVisible).toList();
    }

    void choose(String id) {
        chosen = id == null ? "" : id;
        shown.forEach((key, tile) -> tile.chosen(key.equals(chosen)));
    }

    // --- Layout --------------------------------------------------------------------------------

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    private boolean stacked(double width) {
        return heads.size() * NARROWEST_DAY > width;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return 700;
    }

    @Override protected double computePrefHeight(double width) {
        double inner = (width <= 0 ? 700 : width) - snappedLeftInset() - snappedRightInset();
        return (stacked(inner) ? stack(inner, false) : board(inner, false)) + snappedTopInset() + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        double inner = getWidth() - snappedLeftInset() - snappedRightInset();
        if (stacked(inner)) stack(inner, true);
        else board(inner, true);
    }

    @Override protected void setWidth(double value) {
        super.setWidth(value);
        double inner = value - snappedLeftInset() - snappedRightInset();
        if (inner <= 0 || heads.isEmpty()) return;
        // Below each other the bands are gone, so every tile says itself when it is.
        boolean below = stacked(inner);
        double tile = below ? stackedTile(inner) : Math.floor(inner / heads.size()) - 2 * PAD;
        shown.values().forEach(entry -> {
            entry.alwaysTimed(below);
            entry.fit(tile);
        });
        rows.forEach(row -> row.band().setVisible(!below));
        // One line for all of them or two for all of them, so the days stay level.
        double column = Math.floor(inner / heads.size());
        boolean beside = below || heads.stream().allMatch(head -> head.width() <= column);
        heads.forEach(head -> head.arrange(beside, below));
        if (below == turned) return;
        turned = below;
        Platform.runLater(onTurned);
    }

    private static int stackedColumns(double width) {
        return Math.max(1, (int) (width / STACKED_COLUMN));
    }

    private static double stackedTile(double width) {
        int columns = stackedColumns(width);
        return Math.floor((width - 2 * PAD - (columns - 1) * GAP) / columns);
    }

    private double board(double width, boolean place) {
        if (heads.isEmpty()) return 0;
        double column = Math.floor(width / heads.size()), inside = column - 2 * PAD;
        double top = 0;
        for (Head head : heads) top = Math.max(top, head.box().prefHeight(column));
        List<List<double[]>> heights = new ArrayList<>(), closed = new ArrayList<>();
        double fixed = top + HEAD_GAP + rows.size() * (BAND + PAD);
        for (Row row : rows) {
            List<double[]> cells = row.cells().stream().map(cell -> cell.tiles().stream().mapToDouble(tile -> tile.prefHeight(inside)).toArray()).toList();
            heights.add(cells);
            List<double[]> waiting = new ArrayList<>();
            for (int day = 0; day < cells.size(); day++) {
                Cell cell = row.cells().get(day);
                if (limit(cell, 0) == 0) waiting.add(cell.count() > cell.tiles().size() ? endless(cells.get(day)) : cells.get(day));
            }
            closed.add(waiting);
        }
        int limit = BoardFit.limit(closed, GAP, MORE, fixed, room, BoardFit.minimum(room));
        double y = top + HEAD_GAP;
        for (int index = 0; index < rows.size(); index++) {
            Row row = rows.get(index);
            if (place) row.band().resizeRelocate(0, y, width, BAND);
            y += BAND;
            double height = 0;
            for (int day = 0; day < heads.size(); day++) {
                Cell cell = row.cells().get(day);
                double[] sizes = heights.get(index).get(day);
                int count = shown(cell, limit(cell, limit));
                height = Math.max(height, height(sizes, count, cell.count() > count));
                if (place) place(cell, day * column + PAD, y + 1, inside, sizes, count);
            }
            y += height + PAD;
        }
        double height = Math.max(y, room);
        if (place) {
            for (int day = 0; day < heads.size(); day++) {
                heads.get(day).box().resizeRelocate(day * column, 0, column, top);
                heads.get(day).column().resizeRelocate(day * column, 0, column, Math.max(height, getHeight()));
            }
        }
        return height;
    }

    /** A cell with more dates than tiles never counts as shown in full, so its line "+ 5 weitere" gets its room. */
    private static double[] endless(double[] sizes) {
        double[] more = Arrays.copyOf(sizes, sizes.length + 1);
        more[sizes.length] = 1e6;
        return more;
    }

    /** The number of tiles shown; what has no tile yet waits behind the number as well. */
    private static int shown(Cell cell, int limit) {
        return Math.min(cell.tiles().size(), BoardFit.shown(cell.count(), limit));
    }

    private static double height(double[] sizes, int count, boolean more) {
        double height = more ? MORE : 0;
        for (int index = 0; index < count; index++) height += sizes[index] + GAP;
        return height;
    }

    private void place(Cell cell, double x, double y, double width, double[] heights, int count) {
        for (int index = 0; index < cell.tiles().size(); index++) {
            EventTile tile = cell.tiles().get(index);
            tile.setVisible(index < count);
            if (index >= count) continue;
            tile.resizeRelocate(snapPositionX(x), snapPositionY(y), width, heights[index]);
            y += heights[index] + GAP;
        }
        more(cell, x, y, width, count);
    }

    private void more(Cell cell, double x, double y, double width, int count) {
        int hidden = cell.count() - count;
        cell.more().setVisible(hidden > 0);
        if (hidden <= 0) return;
        cell.more().setText(full(cell) ? "Alle " + cell.count() + " in der Liste" : "+ " + hidden + " weitere");
        cell.more().resizeRelocate(x, y, Math.min(width, cell.more().prefWidth(-1)), MORE - 2);
    }

    /** Whether the board shows as many dates of a cell as it ever will; the rest is for the list. */
    private boolean full(Cell cell) {
        return opened.contains(cell.key()) || cell.count() > OPENED;
    }

    /**
     * The narrow form: one day below the other, its dates in as many columns as fit, one after the other. Every tile
     * says itself when it is, and what is left out says which part of the day it belongs to.
     */
    private double stack(double width, boolean place) {
        int columns = stackedColumns(width);
        double column = stackedTile(width), y = 0;
        for (int day = 0; day < heads.size(); day++) {
            Head head = heads.get(day);
            double top = y, height = head.box().prefHeight(width);
            if (place) head.box().resizeRelocate(0, y, width, height);
            y += height + 2;
            List<EventTile> line = new ArrayList<>();
            List<Cell> cut = new ArrayList<>();
            for (Row row : rows) {
                Cell cell = row.cells().get(day);
                int count = shown(cell, limit(cell, STACKED));
                line.addAll(cell.tiles().subList(0, count));
                if (place) for (int index = 0; index < cell.tiles().size(); index++) cell.tiles().get(index).setVisible(index < count);
                if (place) cell.more().setVisible(cell.count() > count);
                if (cell.count() > count) cut.add(cell);
            }
            for (int index = 0; index < line.size(); index += columns) {
                List<EventTile> beside = line.subList(index, Math.min(line.size(), index + columns));
                double tallest = 0;
                for (EventTile tile : beside) tallest = Math.max(tallest, tile.prefHeight(column));
                for (int at = 0; place && at < beside.size(); at++) {
                    beside.get(at).resizeRelocate(PAD + at * (column + GAP), snapPositionY(y), column, tallest);
                }
                y += tallest + GAP;
            }
            double x = PAD;
            for (Cell cell : cut) {
                String part = cell.slot().label().substring(0, 1).toLowerCase(Locale.GERMAN) + cell.slot().label().substring(1);
                String text = (full(cell) ? "Alle " + cell.count() : "+ " + (cell.count() - shown(cell, limit(cell, STACKED)))) + " " + part;
                if (!text.equals(cell.more().getText())) cell.more().setText(text);
                double wide = Math.min(width - 2 * PAD, cell.more().prefWidth(-1));
                if (x > PAD && x + wide > width - PAD) {
                    x = PAD;
                    y += MORE;
                }
                if (place) cell.more().resizeRelocate(x, y, wide, MORE - 2);
                x += wide + 6;
            }
            if (!cut.isEmpty()) y += MORE;
            y += PAD;
            if (place) head.column().resizeRelocate(0, top, width, y - top);
        }
        return y;
    }

    /** Where today begins while the days stand below each other; 0 when all of them are side by side or today is not shown. */
    double todayAt() {
        if (!stacked(getWidth() - snappedLeftInset() - snappedRightInset())) return 0;
        return heads.stream().filter(head -> head.day().equals(page.today())).mapToDouble(head -> head.box().getLayoutY()).findFirst().orElse(0);
    }
}
