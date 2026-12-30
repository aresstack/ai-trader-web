package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Row;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.research.screener.StockInstruments;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.TableColumns;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * The sectors of a market below the market itself: what they did, and how that compares with the market. A sector opens to
 * its industries and shares. The market stays the first line and shares without a sector the last, however it is sorted.
 */
final class SectorTable extends TreeTableView<Row> {
    /** A lead of this many percentage points fills the bar. */
    private static final Map<Period, Double> FULL = Map.of(Period.DAY, 2.0, Period.WEEK, 4.0, Period.MONTH, 8.0, Period.QUARTER, 15.0);

    private final TreeItem<Row> root = new TreeItem<>();
    private final Map<String, TreeItem<Row>> items = new HashMap<>();
    private final TableColumns columns;
    private Consumer<Row> onShown = row -> { };
    private Consumer<Row> onPicked = row -> { };
    private Consumer<StockFacts> onOpened = stock -> { };
    private Consumer<TreeTableRow<Row>> dress = row -> { };
    private SectorTree tree;
    private boolean updating;
    /** The row to bring into view with the next layout; −1 for none. */
    private int reveal = -1;

    SectorTable() {
        setId("sector-table");
        getStyleClass().add("sector-table");
        setAccessibleText("Branchen");
        setShowRoot(false);
        setRoot(root);
        root.setExpanded(true);

        TreeTableColumn<Row, Row> name = column("sector-name", "Branche", Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER));
        name.setCellFactory(cells -> {
            TextCell cell = new TextCell(Row::name, SectorTable::about, null);
            cell.getStyleClass().add("sector-title");
            return cell;
        });
        TreeTableColumn<Row, Row> line = column("sector-line", "3 Monate", Comparator.comparingDouble(row -> known(row.change(Period.QUARTER))));
        line.setCellFactory(cells -> new LineCell());
        Map<Period, TreeTableColumn<Row, Row>> changes = new EnumMap<>(Period.class), leads = new EnumMap<>(Period.class);
        for (Period period : Period.values()) {
            String id = period.name().toLowerCase(java.util.Locale.ROOT);
            TreeTableColumn<Row, Row> change = column("sector-change-" + id, Texts.title(period), Comparator.comparingDouble(row -> known(row.change(period))));
            change.setCellFactory(cells -> new TextCell(row -> Double.isNaN(row.change(period)) ? "" : Change.percent(row.change(period), 2), row -> "",
                    row -> row.change(period)));
            changes.put(period, change);
            TreeTableColumn<Row, Row> lead = column("sector-lead-" + id, Texts.title(period), Comparator.comparingDouble(row -> known(row.lead(period))));
            lead.setCellFactory(cells -> new LeadCell(period));
            leads.put(period, lead);
        }
        TreeTableColumn<Row, Row> rising = column("sector-rising", "Steigend", Comparator.comparingDouble(row -> row.counted() == 0 ? -1 : (double) row.rising() / row.counted()));
        rising.setCellFactory(cells -> new TextCell(row -> row.level() == Level.STOCK || row.counted() == 0 ? "" : row.rising() + " von " + row.counted(), row -> "", null));
        TreeTableColumn<Row, Row> change = new TreeTableColumn<>("Änderung"), lead = new TreeTableColumn<>("Zum Markt");
        change.setId("sector-change");
        lead.setId("sector-lead");
        change.getColumns().setAll(changes.values());
        lead.getColumns().setAll(leads.values());
        getColumns().setAll(List.of(name, line, change, lead, rising));
        setTreeColumn(name);

        // The strongest of the last month first, until the user sorts differently.
        leads.get(Period.MONTH).setSortType(TreeTableColumn.SortType.DESCENDING);
        setSortPolicy(table -> {
            arrange();
            return true;
        });
        getSortOrder().add(leads.get(Period.MONTH));

        List<TableColumnBase<?, ?>> numbers = new ArrayList<>(changes.values());
        numbers.addAll(leads.values());
        numbers.add(rising);
        TableColumns fit = TableColumns.of(this, "sectors").always(name, changes.get(Period.DAY)).fills(name, 190)
                .optional(leads.get(Period.MONTH), leads.get(Period.WEEK), leads.get(Period.QUARTER), leads.get(Period.DAY), line, rising,
                        changes.get(Period.MONTH), changes.get(Period.WEEK), changes.get(Period.QUARTER))
                .numbers(numbers.toArray(TableColumnBase[]::new))
                .explain(line, "Verlauf der letzten drei Monate. Grün heißt höher als am Anfang, rot tiefer.")
                .explain(rising, "So viele Aktien sind am letzten Handelstag gestiegen.");
        for (Period period : Period.values()) {
            fit.explain(changes.get(period), period == Period.DAY ? "Gegen den Schluss des Handelstags davor. Größere Unternehmen zählen mehr."
                    : "Veränderung " + Texts.within(period) + ". Größere Unternehmen zählen mehr.");
            fit.explain(leads.get(period), "Eigene Veränderung minus Veränderung des ganzen Markts " + Texts.within(period)
                    + ", in Prozentpunkten. +2 heißt: zwei Punkte besser als der Markt.");
        }
        columns = fit.install();

        setRowFactory(table -> {
            TreeTableRow<Row> row = new TreeTableRow<>() {
                @Override protected void updateItem(Row value, boolean empty) {
                    super.updateItem(value, empty);
                    boolean market = !empty && value != null && value.level() == Level.MARKET;
                    pseudoClassStateChanged(MARKET, market);
                    pseudoClassStateChanged(GROUP, !empty && value != null && (value.level() == Level.SECTOR || value.level() == Level.INDUSTRY));
                }
            };
            row.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && row.getItem() != null) row.getItem().stock().ifPresent(onOpened);
            });
            dress.accept(row);
            return row;
        });
        getSelectionModel().selectedItemProperty().addListener((observable, before, item) -> {
            if (updating || item == null || item.getValue() == null) return;
            onShown.accept(item.getValue());
            onPicked.accept(item.getValue());
        });
        setOnKeyPressed(event -> {
            Row row = selected().orElse(null);
            if (event.getCode() != KeyCode.ENTER || row == null) return;
            if (row.level() == Level.STOCK) row.stock().ifPresent(onOpened);
            else if (items.containsKey(row.key())) items.get(row.key()).setExpanded(!items.get(row.key()).isExpanded());
            event.consume();
        });
        InstrumentDrag.source(this, () -> selected().flatMap(Row::stock).map(StockInstruments::dragged));
    }

    private static final javafx.css.PseudoClass MARKET = javafx.css.PseudoClass.getPseudoClass("market"), GROUP = javafx.css.PseudoClass.getPseudoClass("group");

    TableColumns columns() {
        return columns;
    }

    /** The row that is selected now, whether by the user or by {@link #select}. */
    void onShown(Consumer<Row> listener) {
        onShown = listener;
    }

    /** The user has selected a row. */
    void onPicked(Consumer<Row> listener) {
        onPicked = listener;
    }

    /** The user wants the large chart of a share. */
    void onOpened(Consumer<StockFacts> listener) {
        onOpened = listener;
    }

    /** Called for every new row of the table, e.g. to give it a menu. */
    void dress(Consumer<TreeTableRow<Row>> dresser) {
        dress = dresser;
    }

    Optional<Row> selected() {
        return Optional.ofNullable(getSelectionModel().getSelectedItem()).map(TreeItem::getValue);
    }

    /** The sector that did best against the market over the last month. */
    Optional<Row> strongest() {
        return tree == null ? Optional.empty() : tree.sectors().stream().filter(sector -> sector.sector().isPresent())
                .max(Comparator.comparingDouble(sector -> known(sector.lead(Period.MONTH))));
    }

    /** Whether any sector is open. */
    boolean opened() {
        return root.getChildren().stream().anyMatch(item -> item.isExpanded() && !item.isLeaf());
    }

    /** Closes every sector; the selection goes to the sector of what was selected. */
    void collapse() {
        String key = selected().map(row -> {
            Row above = row;
            for (Row parent = tree.parent(row).orElse(null); parent != null; parent = tree.parent(parent).orElse(null)) above = parent;
            return above.key();
        }).orElse(null);
        updating = true;
        try {
            items.values().forEach(item -> item.setExpanded(false));
        } finally {
            updating = false;
        }
        if (key != null) select(key, true);
    }

    // ── Rows ────────────────────────────────────────────────────

    /** Shows this state; what is opened and what is selected stays, as far as it is still there. */
    void show(SectorTree next) {
        String selected = selected().map(Row::key).orElse(null);
        tree = next;
        updating = true;
        try {
            Map<String, TreeItem<Row>> before = new HashMap<>(items);
            items.clear();
            List<TreeItem<Row>> top = new ArrayList<>();
            if (next != null) {
                top.add(item(next.market(), before));
                next.sectors().forEach(sector -> top.add(item(sector, before)));
            }
            children(root, sorted(top));
        } finally {
            updating = false;
        }
        refresh();
        if (selected != null) select(selected, false);
        columns.refresh();
    }

    private TreeItem<Row> item(Row row, Map<String, TreeItem<Row>> before) {
        TreeItem<Row> item = before.getOrDefault(row.key(), null);
        if (item == null) item = new TreeItem<>(row);
        else item.setValue(row);
        items.put(row.key(), item);
        children(item, sorted(row.rows().stream().map(inside -> item(inside, before)).toList()));
        return item;
    }

    private static void children(TreeItem<Row> parent, List<TreeItem<Row>> wanted) {
        if (!parent.getChildren().equals(wanted)) parent.getChildren().setAll(wanted);
    }

    /** By the columns the user has clicked; the market first and what nobody has classified last. */
    private List<TreeItem<Row>> sorted(List<TreeItem<Row>> rows) {
        Comparator<TreeItem<Row>> order = null;
        for (TreeTableColumn<Row, ?> column : getSortOrder()) {
            @SuppressWarnings("unchecked") Comparator<Row> own = (Comparator<Row>) column.getComparator();
            Comparator<TreeItem<Row>> next = Comparator.comparing(TreeItem::getValue, column.getSortType() == TreeTableColumn.SortType.DESCENDING ? own.reversed() : own);
            order = order == null ? next : order.thenComparing(next);
        }
        Comparator<TreeItem<Row>> places = Comparator.comparingInt(item -> item.getValue().level() == Level.MARKET ? 0 : SectorTree.UNKNOWN.equals(item.getValue().key()) ? 2 : 1);
        return rows.stream().sorted(order == null ? places : places.thenComparing(order)).toList();
    }

    private void arrange() {
        if (tree == null) return;
        String selected = selected().map(Row::key).orElse(null);
        updating = true;
        try {
            List<TreeItem<Row>> top = new ArrayList<>(List.of(items.get(tree.market().key())));
            tree.sectors().forEach(sector -> top.add(items.get(sector.key())));
            children(root, sorted(top));
            for (TreeItem<Row> item : List.copyOf(items.values())) {
                if (!item.getValue().rows().isEmpty()) children(item, sorted(item.getValue().rows().stream().map(row -> items.get(row.key())).toList()));
            }
        } finally {
            updating = false;
        }
        if (selected != null) select(selected, false);
    }

    /** Selects a row and opens what it is in; returns false when the market has no such row. */
    boolean select(String key, boolean intoView) {
        TreeItem<Row> item = key == null ? null : items.get(key);
        if (item == null) {
            getSelectionModel().clearSelection();
            return false;
        }
        updating = true;
        try {
            for (TreeItem<Row> parent = item.getParent(); parent != null; parent = parent.getParent()) parent.setExpanded(true);
            int index = getRow(item);
            if (getSelectionModel().getSelectedIndex() != index || getSelectionModel().getSelectedItem() != item) getSelectionModel().clearAndSelect(index);
            if (intoView) {
                reveal = index;
                requestLayout();
            }
        } finally {
            updating = false;
        }
        onShown.accept(item.getValue());
        return true;
    }

    /** Whether a row can be seen is only known after the table has been laid out. */
    @Override protected void layoutChildren() {
        super.layoutChildren();
        if (reveal < 0) return;
        int row = reveal;
        reveal = -1;
        Platform.runLater(() -> {
            if (!visible(row)) scrollTo(Math.max(0, row - 3));
        });
    }

    private boolean visible(int row) {
        for (Node child : getChildrenUnmodifiable()) {
            if (child instanceof VirtualFlow<?> flow && flow.getFirstVisibleCell() != null && flow.getLastVisibleCell() != null) {
                return row > flow.getFirstVisibleCell().getIndex() && row < flow.getLastVisibleCell().getIndex();
            }
        }
        return false;
    }

    // ── Cells ───────────────────────────────────────────────────

    private static double known(double value) {
        return Double.isNaN(value) ? Double.NEGATIVE_INFINITY : value;
    }

    /** What the name alone does not say. */
    private static String about(Row row) {
        return switch (row.level()) {
            case MARKET -> "Alle Aktien zusammen, größere Unternehmen zählen mehr";
            case SECTOR, INDUSTRY -> row.stocks().size() == 1 ? row.name() + ", eine Aktie" : row.name() + ", " + row.stocks().size() + " Aktien";
            case STOCK -> row.name() + row.stock().map(StockFacts::symbol).filter(symbol -> !symbol.isBlank()).map(symbol -> ", " + symbol).orElse("");
        };
    }

    private static TreeTableColumn<Row, Row> column(String id, String title, Comparator<Row> order) {
        TreeTableColumn<Row, Row> column = new TreeTableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getValue()));
        column.setComparator(order);
        return column;
    }

    private static class TextCell extends TreeTableCell<Row, Row> {
        private final Function<Row, String> text;
        private final Function<Row, String> tip;
        private final ToDoubleFunction<Row> change;

        /** @param change colours the text by the way the price went; null leaves it as it is */
        TextCell(Function<Row, String> text, Function<Row, String> tip, ToDoubleFunction<Row> change) {
            this.text = text;
            this.tip = tip;
            this.change = change;
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            boolean none = empty || row == null;
            setText(none ? null : text.apply(row));
            String more = none ? "" : tip.apply(row);
            setTooltip(more.isBlank() ? null : new Tooltip(more));
            if (change != null) Change.colour(this, none ? Double.NaN : change.applyAsDouble(row), 2);
        }
    }

    /** The lead over the market with a bar below it that grows from the middle: to the right for more, to the left for less. */
    private static final class LeadCell extends TextCell {
        private final Period period;

        LeadCell(Period period) {
            super(row -> row.level() == Level.MARKET || Double.isNaN(row.lead(period)) ? "" : Change.signed(row.lead(period), 1), row -> "", null);
            this.period = period;
            getStyleClass().add("lead");
            widthProperty().addListener((observable, before, width) -> bar());
            heightProperty().addListener((observable, before, height) -> bar());
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            bar();
        }

        private void bar() {
            Row row = getItem();
            double lead = isEmpty() || row == null || row.level() == Level.MARKET ? Double.NaN : row.lead(period), width = getWidth();
            if (Double.isNaN(lead) || width < 20) {
                setStyle(null);
                return;
            }
            double half = width / 2 - 5, long_ = Math.max(1, Math.min(1, Math.abs(lead) / FULL.get(period)) * half);
            double left = lead >= 0 ? width / 2 : width / 2 - long_, right = lead >= 0 ? width / 2 - long_ : width / 2;
            double top = Math.max(0, getHeight() - 5);
            setStyle(String.format(java.util.Locale.ROOT, "-fx-background-color: transparent, %s; -fx-background-insets: 0, %.0f %.1f 2 %.1f; -fx-background-radius: 0, 1.5;",
                    lead >= 0 ? "-at-accent" : "-at-text-faint", top, right, left));
        }
    }

    private static final class LineCell extends TreeTableCell<Row, Row> {
        private final Sparkline line = new Sparkline();

        LineCell() {
            line.setPrefSize(64, 16);
            line.setMaxHeight(16);
            setGraphic(line);
            setText(null);
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            line.setVisible(!empty && row != null);
            if (empty || row == null) {
                line.clear();
                return;
            }
            line.show(Arrays.stream(row.line()).boxed().toList(), 0);
        }
    }
}
