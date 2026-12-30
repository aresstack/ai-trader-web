package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelSettings.ColumnLayout;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.ui.ColumnMemory;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeSortMode;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** The watchlist as a table for a wide window: columns to choose, move and sort by, groups that fold, several rows to mark. */
public final class WatchTable implements WatchView {
    private static final String COLUMN_ID = "quote-column-";

    private final TreeTableView<WatchRow> table = new TreeTableView<>();
    private final WatchFlow flow = new WatchFlow(table);
    /** The column that is indented in a list without groups: none that is shown, so no room is lost to arrows nobody sees. */
    private final TreeTableColumn<WatchRow, String> nowhere = new TreeTableColumn<>();
    private final Map<QuoteColumn, TreeTableColumn<WatchRow, WatchRow.Cell>> columns = new EnumMap<>(QuoteColumn.class);
    private final WatchCells cells;
    private final Map<WatchRow, TreeItem<WatchRow>> items = new HashMap<>();
    /** The heads by their group, so a group keeps its item, and with it the state of folding, while its rows change. */
    private final Map<String, TreeItem<WatchRow>> heads = new HashMap<>();
    private final TableColumns fit;
    private final WatchLayout layout;
    private final WatchActions actions;
    /** The columns for what the user writes himself that he has switched on although nothing is written yet. */
    private final Set<QuoteColumn> asked = EnumSet.noneOf(QuoteColumn.class);
    /** Those in which something is written on the list on screen. */
    private final Set<QuoteColumn> written = EnumSet.noneOf(QuoteColumn.class);
    /** Whether the list has groups at all. */
    private boolean grouped;
    /** The table follows its window at the moment; what it reports meanwhile is not the user's doing. */
    private boolean following;

    WatchTable(WatchLayout layout, Map<QuoteColumn, SuppliedColumn> supplied, FxWorkspace workspace, WatchActions actions) {
        this.layout = layout;
        this.actions = actions;
        cells = new WatchCells(actions, supplied);
        table.setId("watchlist-entries");
        table.setShowRoot(false);
        table.setRoot(new TreeItem<>());
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setSortMode(TreeSortMode.ALL_DESCENDANTS);
        // The window says over the table why it is empty.
        table.setPlaceholder(new Label());
        table.setTableMenuButtonVisible(false);
        for (QuoteColumn quote : QuoteColumn.values()) {
            if (quote.shown() && (!quote.supplied() || supplied.containsKey(quote))) columns.put(quote, column(quote));
        }
        table.setTreeColumn(nowhere);
        table.setRowFactory(ignored -> row());
        InstrumentDrag.source(table, event -> WatchFlow.pressed(event).flatMap(actions::taken));
        // The window puts the rows in order; the table only says which column the user has clicked.
        table.setSortPolicy(ignored -> true);
        table.getSortOrder().addListener((ListChangeListener<TreeTableColumn<WatchRow, ?>>) change -> sorted());
        table.getSelectionModel().getSelectedItems().addListener((ListChangeListener<TreeItem<WatchRow>>) change -> {
            if (!following) actions.marked();
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DELETE) actions.remove();
        });
        ListPick.in(table, workspace, WatchTransfers::any);
        table.getColumns().setAll(columns.values());
        following = true;
        try {
            fit = fitted();
        } finally {
            following = false;
        }
        showPersonal();
        fit.onUserChange(this::showPersonal);
        table.getVisibleLeafColumns().addListener((ListChangeListener<TreeTableColumn<WatchRow, ?>>) change -> arrangeCells());
        arrangeCells();
    }

    /** A column for what the user writes himself only takes room once he has written something, or while he wants to. */
    private void showPersonal() {
        boolean before = following;
        following = true;
        try {
            columns.forEach((quote, column) -> {
                if (quote.personal()) fit.show(column, written.contains(quote) || asked.contains(quote));
            });
        } finally {
            following = before;
        }
    }

    /** @param rows all of the list, also those a search hides: a column does not come and go with every letter */
    void noted(Collection<WatchRow> rows) {
        written.clear();
        for (QuoteColumn quote : columns.keySet()) if (quote.personal() && rows.stream().anyMatch(row -> row.raw(quote) != null)) written.add(quote);
        showPersonal();
    }

    /** The boxes stand at the left edge, whichever column is there. Groups fold in the name, or in the number that stands for it. */
    private void arrangeCells() {
        TreeTableColumn<WatchRow, ?> first = table.getVisibleLeafColumns().isEmpty() ? null : table.getVisibleLeafColumn(0);
        TreeTableColumn<WatchRow, ?> folding = !grouped ? null : Stream.of(QuoteColumn.NAME, QuoteColumn.WKN, QuoteColumn.ISIN).map(columns::get)
                .filter(TreeTableColumn::isVisible).findFirst().orElse(null);
        if (!cells.arrange(first, folding, !columns.get(QuoteColumn.NAME).isVisible())) return;
        table.setTreeColumn(folding == null ? nowhere : folding);
        table.refresh();
    }

    private TableColumns fitted() {
        TableColumns fitted = TableColumns.of(table, new Memory()).fills(columns.get(QuoteColumn.NAME))
                .names(of(QuoteColumn.NAME, QuoteColumn.WKN, QuoteColumn.ISIN))
                .always(of(QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT))
                .optional(of(QuoteColumn.CHANGE, QuoteColumn.WISH, QuoteColumn.LINE, QuoteColumn.ALERT, QuoteColumn.NOTE, QuoteColumn.NEXT_DATE, QuoteColumn.TIME,
                        QuoteColumn.SINCE_ADDED, QuoteColumn.YEAR_RANGE, QuoteColumn.BID, QuoteColumn.ASK, QuoteColumn.SPREAD,
                        QuoteColumn.HIGH, QuoteColumn.LOW, QuoteColumn.PREVIOUS_CLOSE, QuoteColumn.OPEN, QuoteColumn.VOLUME_RATIO, QuoteColumn.VOLUME,
                        QuoteColumn.BID_SIZE, QuoteColumn.ASK_SIZE, QuoteColumn.EXCHANGE, QuoteColumn.VENUE, QuoteColumn.WKN,
                        QuoteColumn.ISIN, QuoteColumn.CURRENCY));
        columns.forEach((quote, column) -> {
            fitted.explain(column, quote.description());
            if (numeric(quote)) fitted.numbers(column);
            if (!quote.defaultVisible()) fitted.offAtFirst(column);
        });
        return fitted.install();
    }

    private static boolean numeric(QuoteColumn quote) {
        return switch (quote.kind()) {
            case PRICE, SIZE, CHANGE, PERCENT, FACTOR, TIME -> true;
            case TEXT, DATE, HINT, PICTURE -> false;
        };
    }

    /** The columns of these values, as far as there are any. */
    private TreeTableColumn<?, ?>[] of(QuoteColumn... quotes) {
        return Arrays.stream(quotes).map(columns::get).filter(Objects::nonNull).toArray(TreeTableColumn[]::new);
    }

    @Override public Parent node() {
        return table;
    }

    /** The choice of columns for the menus of the window. */
    public TableColumns columns() {
        return fit;
    }

    /** The settings have changed from outside: take over columns, widths and the sorted column. */
    void reload() {
        following = true;
        try {
            fit.reload();
        } finally {
            following = false;
        }
        showPersonal();
        showOrder();
    }

    // ── Sorting ────────────────────────────────────────────────

    /** The arrow in the title says by which column the rows are sorted; an order without a column has none. */
    private void showOrder() {
        WatchlistSettings settings = layout.shown();
        TreeTableColumn<WatchRow, WatchRow.Cell> column = QuoteColumn.parse(settings.sortColumn()).map(columns::get).filter(fit::isWanted).orElse(null);
        boolean before = following;
        following = true;
        try {
            if (column == null) {
                if (!table.getSortOrder().isEmpty()) table.getSortOrder().clear();
                return;
            }
            TreeTableColumn.SortType type = settings.sortAscending() ? TreeTableColumn.SortType.ASCENDING : TreeTableColumn.SortType.DESCENDING;
            if (column.getSortType() != type) column.setSortType(type);
            if (!table.getSortOrder().equals(List.of(column))) table.getSortOrder().setAll(List.of(column));
        } finally {
            following = before;
        }
    }

    private void sorted() {
        if (following) return;
        if (table.getSortOrder().isEmpty()) {
            actions.sorted(null, true);
            return;
        }
        TreeTableColumn<WatchRow, ?> column = table.getSortOrder().get(0);
        actions.sorted((QuoteColumn) column.getUserData(), column.getSortType() == TreeTableColumn.SortType.ASCENDING);
    }

    private TreeTableColumn<WatchRow, WatchRow.Cell> column(QuoteColumn quote) {
        TreeTableColumn<WatchRow, WatchRow.Cell> column = new TreeTableColumn<>(quote.label());
        column.setUserData(quote);
        column.setId(COLUMN_ID + quote.id());
        column.setSortable(quote.sortable());
        column.setCellValueFactory(cell -> cell.getValue().getValue() == null ? new ReadOnlyObjectWrapper<>()
                : cell.getValue().getValue().cell(quote));
        column.setComparator(Comparator.comparing(cell -> cell == null ? null : cell.raw(), QuoteColumn::compare));
        column.setCellFactory(ignored -> cells.of(quote, column));
        column.sortTypeProperty().addListener((observable, oldValue, value) -> {
            if (table.getSortOrder().contains(column)) sorted();
        });
        return column;
    }

    // ── Rows ───────────────────────────────────────────────────

    @Override public void show(List<WatchSection> sections) {
        List<WatchRow> marked = marked();
        grouped = sections.stream().anyMatch(section -> section.head() != null);
        arrangeCells();
        boolean top = WatchLines.atTop(table);
        following = true;
        boolean moved;
        try {
            moved = fill(sections);
        } finally {
            following = false;
        }
        showOrder();
        // What JavaFX makes of a selection whose rows move is anybody's guess, so it is set again.
        if (moved && !marked.isEmpty()) mark(marked, false);
        if (moved && top) toTop();
    }

    private boolean fill(List<WatchSection> sections) {
        Map<TreeItem<WatchRow>, List<TreeItem<WatchRow>>> wanted = new java.util.LinkedHashMap<>();
        List<TreeItem<WatchRow>> top = new ArrayList<>();
        Set<WatchRow> shown = new java.util.HashSet<>();
        Set<String> groups = new java.util.HashSet<>();
        for (WatchSection section : sections) {
            List<TreeItem<WatchRow>> members = new ArrayList<>();
            for (WatchRow row : section.rows()) {
                shown.add(row);
                members.add(items.computeIfAbsent(row, TreeItem::new));
            }
            if (section.head() == null) {
                top.addAll(members);
                continue;
            }
            TreeItem<WatchRow> head = heads.computeIfAbsent(section.head().group(), group -> head(section));
            // Another number behind the same name.
            if (!head.getValue().headline().equals(section.head().headline())) head.setValue(section.head());
            boolean open = !section.folds() || !layout.now().collapsedGroups().contains(section.head().group());
            if (head.isExpanded() != open) head.setExpanded(open);
            groups.add(section.head().group());
            wanted.put(head, members);
            top.add(head);
        }
        TreeItem<WatchRow> root = table.getRoot();
        // A row that changes its group leaves the old one first: it has one parent at a time.
        boolean moved = false;
        for (TreeItem<WatchRow> parent : parents()) moved |= parent.getChildren().removeIf(item -> !wanted.getOrDefault(parent, top).contains(item));
        for (Map.Entry<TreeItem<WatchRow>, List<TreeItem<WatchRow>>> each : wanted.entrySet()) {
            if (each.getKey().getChildren().equals(each.getValue())) continue;
            each.getKey().getChildren().setAll(each.getValue());
            moved = true;
        }
        if (!root.getChildren().equals(top)) {
            root.getChildren().setAll(top);
            moved = true;
        }
        items.keySet().retainAll(shown);
        heads.keySet().retainAll(groups);
        return moved;
    }

    private List<TreeItem<WatchRow>> parents() {
        List<TreeItem<WatchRow>> parents = new ArrayList<>(List.of(table.getRoot()));
        parents.addAll(heads.values());
        return parents;
    }

    private TreeItem<WatchRow> head(WatchSection section) {
        TreeItem<WatchRow> item = new TreeItem<>(section.head());
        item.setExpanded(true);
        item.expandedProperty().addListener((observable, before, expanded) -> {
            if (following) return;
            if (WatchSection.isUrgent(item.getValue())) item.setExpanded(true);
            else actions.folded(item.getValue(), !expanded);
        });
        return item;
    }

    @Override public List<WatchRow> marked() {
        return table.getSelectionModel().getSelectedItems().stream().filter(Objects::nonNull)
                .map(TreeItem::getValue).filter(row -> row != null && !row.isHead()).toList();
    }

    private Optional<WatchRow> single() {
        List<WatchRow> marked = marked();
        return marked.size() == 1 ? Optional.of(marked.getFirst()) : Optional.empty();
    }

    @Override public void toTop() {
        if (!table.getRoot().getChildren().isEmpty()) table.scrollTo(0);
    }

    @Override public boolean atEnd() {
        return table.getFocusModel().getFocusedIndex() >= table.getExpandedItemCount() - 1;
    }

    @Override public void mark(Collection<WatchRow> rows, boolean intoView) {
        boolean before = following;
        following = true;
        try {
            table.getSelectionModel().clearSelection();
            int first = -1;
            for (WatchRow row : rows) {
                TreeItem<WatchRow> item = items.get(row);
                // Selecting something in a folded group would open the group.
                if (item == null || !visible(item)) continue;
                int index = table.getRow(item);
                table.getSelectionModel().select(index);
                if (first < 0) first = index;
            }
            if (intoView && first >= 0) flow.reveal(first);
        } finally {
            following = before;
        }
    }

    @Override public void see(WatchRow row) {
        TreeItem<WatchRow> item = items.get(row);
        if (item != null && visible(item)) flow.reveal(table.getRow(item));
    }

    @Override public Optional<Node> place(WatchRow row) {
        return flow.cell(row);
    }

    private boolean visible(TreeItem<WatchRow> item) {
        TreeItem<WatchRow> parent = item.getParent();
        while (parent != null && parent != table.getRoot()) {
            if (!parent.isExpanded()) return false;
            parent = parent.getParent();
        }
        return parent == table.getRoot();
    }

    @Override public boolean showsLines() {
        TreeTableColumn<WatchRow, WatchRow.Cell> line = columns.get(QuoteColumn.LINE);
        return fit.isWanted(line);
    }

    private TreeTableRow<WatchRow> row() {
        TreeTableRow<WatchRow> row = new TreeTableRow<>() {
            @Override protected void updateItem(WatchRow item, boolean empty) {
                super.updateItem(item, empty);
                boolean head = !empty && item != null && item.isHead();
                StyleSwitch.set(this, "quote-group", head);
                StyleSwitch.set(this, "urgent-group", head && WatchSection.isUrgent(item));
                if (!empty && item != null) actions.onScreen(item);
            }
        };
        row.setOnMouseEntered(event -> actions.hovered(row.isEmpty() ? null : row.getItem(), row));
        row.setOnMouseExited(event -> actions.hovered(null, row));
        RowMark.beforeTheCard(row, () -> row.isEmpty() ? null : row.getItem(), actions);
        row.setOnContextMenuRequested(event -> {
            if (row.isEmpty() || row.getItem() == null) return;
            if (!row.isSelected()) table.getSelectionModel().clearAndSelect(row.getIndex());
            actions.menu(row.getItem(), row, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        return row;
    }

    // ── What the user chose for the columns ────────────────────

    /** The table's part of the settings; a width is only kept when the user has set it himself. */
    private final class Memory implements ColumnMemory.Store {
        @Override public ColumnMemory.Layout load() {
            WatchlistSettings settings = layout.now();
            List<String> order = new ArrayList<>();
            Map<String, Double> widths = new HashMap<>();
            Set<String> hidden = new LinkedHashSet<>(), on = new LinkedHashSet<>();
            for (ColumnLayout column : settings.columns()) {
                QuoteColumn quote = QuoteColumn.parse(column.id()).orElseThrow();
                if (!quote.shown()) continue;
                String name = COLUMN_ID + quote.id();
                order.add(name);
                if (quote != QuoteColumn.NAME && Math.abs(column.width() - quote.defaultWidth()) > 0.5) widths.put(name, column.width());
                if (column.visible() && (!quote.defaultVisible() || asked.contains(quote))) on.add(name);
                if (!column.visible() && quote.defaultVisible()) hidden.add(name);
            }
            List<ColumnMemory.Sort> sort = QuoteColumn.parse(settings.sortColumn()).filter(QuoteColumn::shown)
                    .map(quote -> List.of(new ColumnMemory.Sort(COLUMN_ID + quote.id(), !settings.sortAscending()))).orElse(List.of());
            return new ColumnMemory.Layout(order, widths, hidden, on, sort);
        }

        @Override public void save(ColumnMemory.Layout chosen) {
            Set<QuoteColumn> order = new LinkedHashSet<>();
            for (String name : chosen.order()) QuoteColumn.parse(name.substring(COLUMN_ID.length())).ifPresent(order::add);
            order.addAll(List.of(QuoteColumn.values()));
            List<ColumnLayout> next = new ArrayList<>();
            for (QuoteColumn quote : order) {
                String name = COLUMN_ID + quote.id();
                if (quote.personal() && chosen.shown().contains(name)) asked.add(quote);
                else asked.remove(quote);
                boolean visible = chosen.shown().contains(name) || quote.defaultVisible() && !chosen.hidden().contains(name);
                next.add(new ColumnLayout(quote.id(), visible, chosen.widths().getOrDefault(name, quote.defaultWidth())));
            }
            // A dragged divider says something new with every move of the mouse.
            layout.changeSoon(settings -> settings.withColumns(next));
        }
    }
}
