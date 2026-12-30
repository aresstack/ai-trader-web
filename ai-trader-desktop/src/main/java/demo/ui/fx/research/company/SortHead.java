package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.list.ListColumn;
import com.aresstack.aitrader.application.list.ListOrder;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * What a list is sorted by. With room the names of the columns stand above the rows: a click on one sorts by it, a second
 * click turns the order round. The rows of a narrow window have no columns; a menu takes the place of the names there.
 * The menu of the window offers the same at any width.
 *
 * @param <T> what stands in a row
 */
final class SortHead<T, C extends Enum<C> & ListColumn<T>> {
    private final ColumnPlan plan;
    private final double from;
    private final List<C> columns;
    private final Consumer<ListOrder<T, C>> wished;
    private final Line names;
    private final ChoiceMenu<C> menu = new ChoiceMenu<>("Sortieren nach");
    private final Map<C, Node> cells;
    private final Map<C, Label> marks;
    private ListOrder<T, C> order;
    private boolean some, wide = true;

    /**
     * @param plan   of the list; its first and its last column have no name
     * @param from   width from which the columns stand beside each other
     * @param wished told when the user wants another order
     */
    SortHead(ColumnPlan plan, double from, List<C> columns, ListOrder<T, C> order, Consumer<ListOrder<T, C>> wished) {
        this.plan = plan;
        this.from = from;
        this.columns = List.copyOf(columns);
        this.wished = wished;
        Class<C> kind = columns.getFirst().getDeclaringClass();
        cells = new EnumMap<>(kind);
        marks = new EnumMap<>(kind);
        List<Node> all = new ArrayList<>(List.of(new Region()));
        for (C column : columns) all.add(name(column, plan.right(all.size())));
        all.add(new Region());
        names = new Line(plan, 24, all.toArray(Node[]::new));
        names.getStyleClass().add("list-head");
        for (C column : columns) menu.add(column, column.label());
        menu.setOnChosen(column -> sort(new ListOrder<>(column, false)));
        mark(order);
        arrange();
    }

    private Node name(C column, boolean right) {
        Label mark = Bits.whole("", "sort-mark");
        marks.put(column, mark);
        HBox cell = Bits.click(Bits.line(3, Bits.whole(column.label(), "column-name"), mark), () -> sort(order.clicked(column)));
        cell.setMinWidth(Region.USE_PREF_SIZE);
        if (right) cell.setAlignment(Pos.CENTER_RIGHT);
        cell.setId("sort-" + column.name().toLowerCase(Locale.ROOT));
        Bits.tip(cell, column.meaning());
        cells.put(column, cell);
        return cell;
    }

    /** The names, to stand right above the rows. */
    Line names() {
        return names;
    }

    /** What takes their place in a narrow window. */
    ChoiceMenu<C> menu() {
        return menu;
    }

    // ── Order ─────────────────────────────────────────────────

    ListOrder<T, C> order() {
        return order;
    }

    private void sort(ListOrder<T, C> next) {
        mark(next);
        wished.accept(next);
    }

    private void mark(ListOrder<T, C> next) {
        order = next;
        marks.forEach((column, mark) -> mark.setText(column != order.column() ? "" : order.falling() ? "▼" : "▲"));
        menu.setWanted(order.column());
        menu.setText(order.column().order(order.reversed()));
    }

    /** For the menu of the window. */
    Menu entries() {
        Menu sorting = new Menu("Sortieren");
        ToggleGroup group = new ToggleGroup();
        for (C column : columns) {
            boolean now = order.column() == column;
            RadioMenuItem item = new RadioMenuItem(column.label() + ": " + column.order(now && order.reversed()));
            item.setToggleGroup(group);
            item.setSelected(now);
            item.setOnAction(event -> sort(new ListOrder<>(column, false)));
            sorting.getItems().add(item);
        }
        MenuItem turn = new MenuItem("Umgekehrt");
        turn.setOnAction(event -> sort(order.clicked(order.column())));
        sorting.getItems().addAll(new SeparatorMenuItem(), turn);
        return sorting;
    }

    // ── Room ──────────────────────────────────────────────────

    /** @param some whether there are rows to sort */
    void show(boolean some) {
        this.some = some;
        arrange();
    }

    private void arrange() {
        Bits.show(names, some && wide);
        Bits.show(menu, some && !wide);
    }

    /** Shares the width out among the columns of the head and of all lines, just before the lines are laid out. */
    void fit(double width, List<Region> lines) {
        boolean room = width >= from;
        if (room != wide) {
            wide = room;
            Platform.runLater(this::arrange);
        }
        if (!room) return;
        List<Line> all = new ArrayList<>(List.of(names));
        lines.forEach(line -> all.add((Line) line));
        int before = plan.layout();
        plan.measure(all);
        plan.fit(width);
        if (plan.layout() != before) Platform.runLater(names::requestLayout);
    }

    /**
     * Where a column stands, for somebody who points at it: its name or, where there is no room for names, what stands
     * for it in the first row.
     *
     * @param cell the cell of this column in a line of the list
     */
    Optional<Presentable.Spot> spot(C column, FoldList<T> list, Function<Region, Node> cell) {
        Node name = cells.get(column);
        if (wide && name.isVisible()) return Optional.of(TabContent.Mark.spot(name));
        return list.first().map(line -> {
            TabContent.reveal(line);
            Node there = cell.apply(line);
            return TabContent.Mark.spot(there.isVisible() ? there : line);
        });
    }
}
