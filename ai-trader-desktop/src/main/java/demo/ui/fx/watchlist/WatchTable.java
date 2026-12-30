package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.workspace.PanelSettings.ColumnLayout;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.ColumnMemory;
import demo.ui.fx.ui.RangeBar;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.TextWidths;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeSortMode;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** The watchlist as a table for a wide window: columns to choose, move and sort by, groups that fold, several rows to mark. */
public final class WatchTable implements WatchView {
    private static final String COLUMN_ID = "quote-column-";

    private final TreeTableView<WatchRow> table = new TreeTableView<>();
    /** The column that is indented in a list without groups: none that is shown, so no room is lost to arrows nobody sees. */
    private final TreeTableColumn<WatchRow, String> nowhere = new TreeTableColumn<>();
    private final Map<QuoteColumn, TreeTableColumn<WatchRow, WatchRow.Cell>> columns = new EnumMap<>(QuoteColumn.class);
    private final Map<QuoteColumn, SuppliedColumn> supplied;
    private final Map<WatchRow, TreeItem<WatchRow>> items = new HashMap<>();
    /** The heads by their group, so a group keeps its item, and with it the state of folding, while its rows change. */
    private final Map<String, TreeItem<WatchRow>> heads = new HashMap<>();
    private final TableColumns fit;
    private final WatchLayout layout;
    private final WatchActions actions;
    private final ZoneId zone = ZoneId.systemDefault();
    /** The table follows its window at the moment; what it reports meanwhile is not the user's doing. */
    private boolean following;

    WatchTable(WatchLayout layout, Map<QuoteColumn, SuppliedColumn> supplied, WatchActions actions) {
        this.layout = layout;
        this.supplied = supplied;
        this.actions = actions;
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
        table.setTreeColumn(columns.get(QuoteColumn.NAME));
        table.setRowFactory(ignored -> row());
        // Entries go into any instrument-bound window by drag-and-drop; the head of a group does not drag.
        InstrumentDrag.source(table, () -> single().map(WatchTransfers::of));
        // The window puts the rows in order; the table only says which column the user has clicked.
        table.setSortPolicy(ignored -> true);
        table.getSortOrder().addListener((ListChangeListener<TreeTableColumn<WatchRow, ?>>) change -> sorted());
        table.getSelectionModel().getSelectedItems().addListener((ListChangeListener<TreeItem<WatchRow>>) change -> {
            if (following) return;
            actions.marked();
            List<WatchRow> marked = marked();
            if (table.isFocused() && marked.size() == 1 && table.getSelectionModel().getSelectedItems().size() == 1) actions.chosen(marked.getFirst());
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DELETE) actions.remove();
            if (event.getCode() == KeyCode.ENTER) single().ifPresent(actions::opened);
        });
        AdvisorMay.pick(table, () -> single().ifPresent(actions::chosen));
        table.getColumns().setAll(columns.values());
        following = true;
        try {
            fit = fitted();
        } finally {
            following = false;
        }
    }

    private TableColumns fitted() {
        TableColumns fitted = TableColumns.of(table, new Memory()).fills(columns.get(QuoteColumn.NAME))
                .always(of(QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT))
                .optional(of(QuoteColumn.HINT, QuoteColumn.CHANGE, QuoteColumn.LINE, QuoteColumn.ALERT, QuoteColumn.NEXT_DATE, QuoteColumn.TIME,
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

    @Override public Node node() {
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
        column.setCellFactory(ignored -> switch (quote) {
            case NAME -> new NameCell();
            case LINE -> new LineCell();
            case YEAR_RANGE -> new RangeCell();
            default -> new QuoteCell(quote);
        });
        column.sortTypeProperty().addListener((observable, oldValue, value) -> {
            if (table.getSortOrder().contains(column)) sorted();
        });
        return column;
    }

    // ── Rows ───────────────────────────────────────────────────

    @Override public void show(List<WatchSection> sections) {
        List<WatchRow> marked = marked();
        TreeTableColumn<WatchRow, ?> folding = sections.stream().anyMatch(section -> section.head() != null) ? columns.get(QuoteColumn.NAME) : nowhere;
        if (table.getTreeColumn() != folding) {
            table.setTreeColumn(folding);
            table.refresh();
        }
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
            if (intoView && first >= 0 && !onScreen(first)) table.scrollTo(Math.max(0, first - 2));
        } finally {
            following = before;
        }
    }

    private boolean visible(TreeItem<WatchRow> item) {
        TreeItem<WatchRow> parent = item.getParent();
        while (parent != null && parent != table.getRoot()) {
            if (!parent.isExpanded()) return false;
            parent = parent.getParent();
        }
        return parent == table.getRoot();
    }

    private boolean onScreen(int index) {
        for (Node node : table.lookupAll(".tree-table-row-cell")) {
            if (node instanceof TreeTableRow<?> row && !row.isEmpty() && row.getIndex() == index) {
                return row.getBoundsInParent().getMinY() >= 0 && node.getParent() != null
                        && table.sceneToLocal(node.localToScene(node.getBoundsInLocal())).getMaxY() <= table.getHeight();
            }
        }
        return false;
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
        row.setOnContextMenuRequested(event -> {
            if (row.isEmpty() || row.getItem() == null) return;
            if (!row.isSelected()) table.getSelectionModel().clearAndSelect(row.getIndex());
            actions.menu(row.getItem(), row, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        row.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || row.isEmpty() || row.getItem() == null) return;
            if (event.isControlDown() || event.isShiftDown() || event.isShortcutDown()) return;
            // The head of a group folds through the control's own double click and its arrow.
            if (row.getItem().isHead()) return;
            if (event.getClickCount() == 2) actions.opened(row.getItem());
            else if (event.getClickCount() == 1) actions.chosen(row.getItem());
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
            Set<String> hidden = new LinkedHashSet<>(), asked = new LinkedHashSet<>();
            for (ColumnLayout column : settings.columns()) {
                QuoteColumn quote = QuoteColumn.parse(column.id()).orElseThrow();
                if (!quote.shown()) continue;
                String name = COLUMN_ID + quote.id();
                order.add(name);
                if (quote != QuoteColumn.NAME && Math.abs(column.width() - quote.defaultWidth()) > 0.5) widths.put(name, column.width());
                if (column.visible() && !quote.defaultVisible()) asked.add(name);
                if (!column.visible() && quote.defaultVisible()) hidden.add(name);
            }
            List<ColumnMemory.Sort> sort = QuoteColumn.parse(settings.sortColumn()).filter(QuoteColumn::shown)
                    .map(quote -> List.of(new ColumnMemory.Sort(COLUMN_ID + quote.id(), !settings.sortAscending()))).orElse(List.of());
            return new ColumnMemory.Layout(order, widths, hidden, asked, sort);
        }

        @Override public void save(ColumnMemory.Layout chosen) {
            Set<QuoteColumn> order = new LinkedHashSet<>();
            for (String name : chosen.order()) QuoteColumn.parse(name.substring(COLUMN_ID.length())).ifPresent(order::add);
            order.addAll(List.of(QuoteColumn.values()));
            List<ColumnLayout> next = new ArrayList<>();
            for (QuoteColumn quote : order) {
                String name = COLUMN_ID + quote.id();
                boolean visible = chosen.shown().contains(name) || quote.defaultVisible() && !chosen.hidden().contains(name);
                next.add(new ColumnLayout(quote.id(), visible || !quote.hideable(), chosen.widths().getOrDefault(name, quote.defaultWidth())));
            }
            // A dragged divider says something new with every move of the mouse.
            layout.changeSoon(settings -> settings.withColumns(next));
        }
    }

    // ── Cells ──────────────────────────────────────────────────

    /** The row a cell stands in; null for an empty one. */
    private static WatchRow rowOf(TreeTableCell<WatchRow, ?> cell) {
        return cell.getTableRow() == null ? null : cell.getTableRow().getItem();
    }

    /** The name of the value or of its group. A narrow column gets a short form, never a name that ends in dots. */
    private final class NameCell extends TreeTableCell<WatchRow, WatchRow.Cell> {
        private final RowStar star = new RowStar(actions);
        private final ChangeListener<WatchRow.Star> starred = (observable, before, now) -> setGraphic(now == null ? null : star);
        private WatchRow followed;
        private String whole = "";

        @Override protected void updateItem(WatchRow.Cell item, boolean empty) {
            super.updateItem(item, empty);
            WatchRow row = empty ? null : rowOf(this);
            if (row != followed) {
                if (followed != null) followed.starProperty().removeListener(starred);
                followed = row;
                if (row != null) row.starProperty().addListener(starred);
                star.show(row);
            }
            setGraphic(row == null || row.starProperty().get() == null ? null : star);
            whole = row == null ? "" : row.isHead() ? row.headline() : row.entry().instrumentName();
            AdvisorMay.read(this, row == null ? null : whole);
            setText(row == null ? null : whole);
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            Node text = whole.isEmpty() ? null : lookup(".text");
            if (text == null) return;
            // Where the text begins tells how far a member of a group is indented.
            double room = getWidth() - snappedRightInset() - text.getBoundsInParent().getMinX() - 1;
            String fitting = ShortName.of(whole, room, part -> TextWidths.of(part, getFont()) + 1);
            if (fitting.equals(getText())) return;
            setText(fitting);
            super.layoutChildren();
        }
    }

    private final class QuoteCell extends TreeTableCell<WatchRow, WatchRow.Cell> {
        private final QuoteColumn quote;

        private QuoteCell(QuoteColumn quote) {
            this.quote = quote;
            if (quote != QuoteColumn.HINT) return;
            getStyleClass().add(HintLook.STYLE);
            HintLook.follow(this, hint -> actions.follow(rowOf(this), hint));
        }

        @Override protected void updateItem(WatchRow.Cell item, boolean empty) {
            super.updateItem(item, empty);
            WatchRow row = rowOf(this);
            StyleSwitch.choose(this, empty || row == null || row.isHead() ? List.of() : marks(item), "quote-missing", "price-up", "price-down", "tick-up", "tick-down");
            if (quote == QuoteColumn.HINT) {
                HintLook.put(this, !empty && row != null && item != null && item.raw() instanceof WatchHint hint ? hint : null);
                return;
            }
            setGraphic(null);
            if (empty || row == null) {
                setText(null);
                return;
            }
            if (row.isHead()) {
                setText(null);
                return;
            }
            Object raw = item == null ? null : item.raw();
            SuppliedColumn supplier = supplied.get(quote);
            if (supplier != null) {
                supplier.show(this, row.entry(), raw);
                return;
            }
            // Most values have no date at all; a dash for each of them would only be noise.
            if (quote.kind() == QuoteColumn.Kind.DATE) {
                setText(raw instanceof NextDate next ? next.text() : null);
                return;
            }
            setText(QuoteFormat.format(quote, raw, zone, row.value().now().toLocalDate()));
        }

        /** What stands out about a value; hints, dates and what a supplier shows have their own look. */
        private List<String> marks(WatchRow.Cell item) {
            if (quote == QuoteColumn.HINT || quote.kind() == QuoteColumn.Kind.DATE || supplied.get(quote) != null) return List.of();
            List<String> marks = new ArrayList<>();
            Object raw = item == null ? null : item.raw();
            if (raw == null) marks.add("quote-missing");
            int direction = quote.kind() == QuoteColumn.Kind.CHANGE ? QuoteFormat.direction(raw) : 0;
            if (direction != 0) marks.add(direction > 0 ? "price-up" : "price-down");
            if (item != null && item.tick() != 0) marks.add(item.tick() > 0 ? "tick-up" : "tick-down");
            return marks;
        }
    }

    /** The small line; it follows its row by itself, because a line has no value to compare. */
    private static final class LineCell extends TreeTableCell<WatchRow, WatchRow.Cell> {
        private final Sparkline line = new Sparkline();
        private final ChangeListener<WatchRow.Course> drawn = (observable, before, course) -> draw(course);
        private WatchRow followed;

        private LineCell() {
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            line.setPrefSize(64, 16);
            line.maxWidthProperty().bind(widthProperty().subtract(10));
        }

        @Override protected void updateItem(WatchRow.Cell item, boolean empty) {
            super.updateItem(item, empty);
            WatchRow row = empty ? null : rowOf(this);
            if (row != null && row.isHead()) row = null;
            if (row != followed) {
                if (followed != null) followed.courseProperty().removeListener(drawn);
                followed = row;
                if (row != null) row.courseProperty().addListener(drawn);
            }
            setGraphic(row == null ? null : line);
            if (row != null) draw(row.courseProperty().get());
        }

        private void draw(WatchRow.Course course) {
            if (course == null) line.clear();
            else line.show(course.places(), course.prices(), course.reference());
        }
    }

    /** Where the price stands between the low and the high of the last 52 weeks. */
    private static final class RangeCell extends TreeTableCell<WatchRow, WatchRow.Cell> {
        private final RangeBar bar = new RangeBar();

        private RangeCell() {
            bar.setPrefWidth(64);
        }

        @Override protected void updateItem(WatchRow.Cell item, boolean empty) {
            super.updateItem(item, empty);
            WatchRow row = empty ? null : rowOf(this);
            BigDecimal place = item == null || !(item.raw() instanceof BigDecimal position) ? null : position;
            boolean known = row != null && !row.isHead() && place != null;
            setGraphic(known ? bar : null);
            if (!known) {
                setAccessibleText(null);
                return;
            }
            bar.set(0, place.doubleValue(), 100);
            setAccessibleText(yearText(row.value()));
        }
    }

    /** E.g. "12 % unter dem Hoch, 45 % über dem Tief der letzten 52 Wochen". */
    static String yearText(Watched value) {
        PriceRange year = value.year().orElse(null);
        BigDecimal last = value.last().orElse(value.figures() == null ? null : value.figures().newest().close());
        if (year == null || last == null) return "";
        return BriefingText.percent(year.belowHigh(last)) + " unter dem Hoch, " + BriefingText.percent(year.aboveLow(last)) + " über dem Tief der letzten 52 Wochen";
    }
}
