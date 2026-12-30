package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A month of trading days, a week per row. Every day shows its most important names; its number leads to the week it
 * lies in. Weekends have no column of their own: what happens on one stands with the Friday before it.
 */
final class MonthBoard extends Region {
    /** Narrower than this the names of a day would be cut, so the month is not offered. */
    static final double NARROWEST = 5 * 122;
    private static final double HEAD = 22, NUMBER = 20, GAP = 2, PAD = 4, MORE = 18, LOWEST_WEEK = 86;
    private static final int DAYS = 5, MOST = 12;

    private record Cell(Region box, Hyperlink number, Label exchange, List<EventTile> tiles, int count, Hyperlink more) {
    }

    private final Function<CalendarItem, EventTile> tiles;
    private final Consumer<LocalDate> onWeek;
    private final Map<String, EventTile> shown = new LinkedHashMap<>();
    private final List<Label> names = new ArrayList<>();
    private List<List<Cell>> weeks = List.of();
    private double room;
    private String chosen = "";

    /** @param onWeek opens the week of a day */
    MonthBoard(Function<CalendarItem, EventTile> tiles, Consumer<LocalDate> onWeek) {
        this.tiles = tiles;
        this.onWeek = onWeek;
        getStyleClass().add("month-board");
        for (int index = 1; index <= DAYS; index++) {
            Label name = new Label(DayOfWeek.of(index).getDisplayName(TextStyle.FULL, Locale.GERMAN));
            name.getStyleClass().add("event-month-name");
            names.add(name);
        }
    }

    void show(EventPage page) {
        shown.clear();
        List<Node> nodes = new ArrayList<>(names);
        List<List<Cell>> newWeeks = new ArrayList<>();
        LocalDate monday = page.from().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        // A month that starts on a weekend begins with the Monday after it.
        if (ChronoUnit.DAYS.between(monday, page.from()) >= DAYS) monday = monday.plusWeeks(1);
        for (; !monday.isAfter(page.to()); monday = monday.plusWeeks(1)) {
            List<Cell> week = new ArrayList<>();
            for (int index = 0; index < DAYS; index++) week.add(cell(page, monday.plusDays(index), nodes));
            newWeeks.add(week);
        }
        weeks = newWeeks;
        getChildren().setAll(nodes);
        if (getScene() != null) applyCss();
        setWidth(getWidth());
        choose(chosen);
        requestLayout();
    }

    private Cell cell(EventPage page, LocalDate day, List<Node> nodes) {
        EventPage.Day known = page.days().stream().filter(entry -> entry.day().equals(day)).findFirst().orElse(null);
        boolean inside = page.contains(day);
        Region box = new Region();
        box.getStyleClass().add("event-month-day");
        if (day.equals(page.today())) box.getStyleClass().add("today");
        if (!inside) box.getStyleClass().add("outside");
        if (known != null && known.exchange().closed()) box.getStyleClass().add("closed");
        Hyperlink number = new Hyperlink(Integer.toString(day.getDayOfMonth()));
        number.getStyleClass().add("event-month-number");
        number.setFocusTraversable(false);
        number.setTooltip(new Tooltip("Woche zeigen"));
        number.setOnAction(event -> onWeek.accept(day));
        Label exchange = new Label(known == null ? "" : known.exchange().text());
        exchange.getStyleClass().add("event-day-exchange");
        if (known != null && !known.exchange().reason().isEmpty()) exchange.setTooltip(new Tooltip(known.exchange().reason()));
        List<CalendarItem> items = new ArrayList<>();
        page.days().stream().filter(entry -> entry.day().equals(day)
                || day.getDayOfWeek() == DayOfWeek.FRIDAY && entry.weekend() && ChronoUnit.DAYS.between(day, entry.day()) <= 2 && entry.day().isAfter(day))
                .forEach(entry -> items.addAll(entry.items()));
        List<EventTile> made = items.stream().limit(MOST).map(tiles).toList();
        made.forEach(tile -> shown.put(tile.item().id(), tile));
        Hyperlink more = new Hyperlink();
        more.getStyleClass().add("event-more");
        more.setFocusTraversable(false);
        more.setOnAction(event -> onWeek.accept(day));
        nodes.add(box);
        nodes.add(number);
        nodes.add(exchange);
        nodes.addAll(made);
        nodes.add(more);
        return new Cell(box, number, exchange, made, items.size(), more);
    }

    void setRoom(double height) {
        if (Math.abs(height - room) < 1) return;
        room = height;
        requestLayout();
    }

    EventTile tile(String id) {
        return shown.get(id);
    }

    List<EventTile> visibleTiles() {
        return shown.values().stream().filter(Node::isVisible).toList();
    }

    void choose(String id) {
        chosen = id == null ? "" : id;
        shown.forEach((key, tile) -> tile.chosen(key.equals(chosen)));
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return NARROWEST;
    }

    @Override protected double computePrefHeight(double width) {
        return HEAD + weeks.size() * Math.max(LOWEST_WEEK, weeks.isEmpty() ? 0 : Math.floor((room - HEAD) / weeks.size()));
    }

    @Override protected void setWidth(double value) {
        super.setWidth(value);
        double inside = Math.floor(value / DAYS) - 2 * PAD;
        if (inside > 0) shown.values().forEach(tile -> tile.fit(inside));
    }

    @Override protected void layoutChildren() {
        if (weeks.isEmpty()) return;
        double column = Math.floor(getWidth() / DAYS), inside = column - 2 * PAD;
        double height = Math.max(LOWEST_WEEK, Math.floor((getHeight() - HEAD) / weeks.size()));
        for (int index = 0; index < DAYS; index++) names.get(index).resizeRelocate(index * column, 0, column, HEAD);
        double y = HEAD;
        for (List<Cell> week : weeks) {
            for (int index = 0; index < DAYS; index++) place(week.get(index), index * column, y, column, inside, height);
            y += height;
        }
    }

    private void place(Cell cell, double x, double y, double column, double inside, double height) {
        cell.box().resizeRelocate(x, y, column, height);
        double number = cell.number().prefWidth(-1);
        cell.number().resizeRelocate(x + PAD, y + 1, number, NUMBER - 2);
        double left = inside - number - PAD;
        // The reason of a closed day is told in full or not at all; the day itself is grey anyway.
        boolean fits = !cell.exchange().getText().isEmpty() && cell.exchange().prefWidth(-1) <= left;
        cell.exchange().setVisible(fits);
        if (fits) cell.exchange().resizeRelocate(x + column - PAD - cell.exchange().prefWidth(-1), y + 2, cell.exchange().prefWidth(-1), NUMBER - 4);
        double top = y + NUMBER, bottom = y + height - 2;
        int placed = 0;
        for (EventTile tile : cell.tiles()) {
            double needed = tile.prefHeight(inside);
            boolean last = placed + 1 == cell.count();
            boolean visible = top + needed + (last ? 0 : MORE) <= bottom;
            tile.setVisible(visible && placed == cell.tiles().indexOf(tile));
            if (!tile.isVisible()) continue;
            tile.resizeRelocate(snapPositionX(x + PAD), snapPositionY(top), inside, needed);
            top += needed + GAP;
            placed++;
        }
        int hidden = cell.count() - placed;
        cell.more().setVisible(hidden > 0);
        if (hidden > 0) {
            cell.more().setText(placed == 0 ? hidden + (hidden == 1 ? " Termin" : " Termine") : "+ " + hidden + " weitere");
            cell.more().resizeRelocate(x + PAD, top, Math.min(inside, cell.more().prefWidth(-1)), MORE - 2);
        }
    }
}
