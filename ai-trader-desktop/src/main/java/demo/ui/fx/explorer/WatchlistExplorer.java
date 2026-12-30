package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.IndexWatchlists;
import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.ColumnLayout;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.informer.IndexWatchlistSupport;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ColumnMemory;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.watchlist.QuoteFormat;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeSortMode;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.util.Duration;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Watchlist as a configurable quote table: optional columns, per-view column order, widths and
 * sorting, user-defined groups that fold, multi-selection and subtle tick highlighting.
 *
 * <p>Selecting a row selects the instrument for group A. Entries and groups belong to the
 * watchlist and are stored through the shared service; the table layout belongs to this view and
 * is reported through the settings callback so the workspace persists it per panel.
 */
public final class WatchlistExplorer implements ExplorerView {
    /** Section for entries without a group once the list has groups at all. */
    static final String UNGROUPED_LABEL = "Ohne Gruppe";
    private static final Duration TICK = Duration.millis(700);
    private static final Duration RESORT_DELAY = Duration.millis(400);
    private static final String COLUMN_ID = "quote-column-";
    private static final Subscription PENDING = () -> { };
    private static final Set<QuoteColumn> TICKING = Set.of(QuoteColumn.LAST, QuoteColumn.BID, QuoteColumn.ASK);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Consumer<WatchlistSettings> onSettingsChanged;
    private final BorderPane root = new BorderPane();
    private final ComboBox<Watchlist> lists = new demo.ui.fx.ui.CompactComboBox<>();
    private final TreeTableView<Row> table = new TreeTableView<>();
    private final Map<QuoteColumn, TreeTableColumn<Row, Cell>> columns = new EnumMap<>(QuoteColumn.class);
    private final Map<QuoteColumn, SuppliedColumn> supplied = new EnumMap<>(QuoteColumn.class);
    private final List<Subscription> supplies = new ArrayList<>();
    private final TableColumns fit;
    private final EmptyState empty = new EmptyState(Icons.STAR, "").loading("Watchlist wird geladen …");
    private final Label status = new Label();
    private final Map<ListingId, Row> rows = new LinkedHashMap<>();
    private final Map<ListingId, Subscription> subscriptions = new HashMap<>();
    private final List<WatchlistSettings> pendingSettings = new ArrayList<>();
    private final PauseTransition resort = new PauseTransition(RESORT_DELAY);
    private final PauseTransition layoutSave = new PauseTransition(Duration.millis(500));
    private final Subscription watchlistChanges;
    private final Subscription events;
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, value) -> connectionChanged(value);
    private final ZoneId zone = ZoneId.systemDefault();
    private WatchlistSettings settings;
    /** What the workspace knows of this view: the last settings sent to it or received from it. */
    private WatchlistSettings known;
    private Watchlist shown;
    private long generation;
    private boolean closed;
    private boolean applying;
    private boolean replacingLists;
    private boolean restoringSelection;

    public WatchlistExplorer(DesktopContext context, FxWorkspace workspace) {
        this(context, workspace, WatchlistSettings.defaults(), settings -> { });
    }

    public WatchlistExplorer(DesktopContext context, FxWorkspace workspace, WatchlistSettings initial,
                             Consumer<WatchlistSettings> onSettingsChanged) {
        this.context = context;
        this.workspace = workspace;
        this.settings = Objects.requireNonNull(initial, "initial");
        this.known = initial;
        this.onSettingsChanged = Objects.requireNonNull(onSettingsChanged, "onSettingsChanged");
        lists.setMaxWidth(Double.MAX_VALUE);
        lists.setMinWidth(0);
        lists.valueProperty().addListener((observable, oldValue, value) -> {
            if (replacingLists) return;
            if (value != null && !applying) change(current -> current.withWatchlist(value.id()));
            showList(value);
        });
        for (SuppliedColumn column : SuppliedColumn.all(context)) supplied.put(column.column(), column);
        applying = true;
        try {
            fit = configureTable();
        } finally {
            applying = false;
        }
        Button columnsButton = new demo.ui.fx.ui.IconButton(Icons.LIST, "Spalten ein- und ausblenden");
        columnsButton.setOnAction(event -> new ContextMenu(fit.items().toArray(MenuItem[]::new))
                .show(columnsButton, Side.BOTTOM, 0, 0));
        Button manage = new demo.ui.fx.ui.IconButton(Icons.MORE, "Watchlist anlegen, umbenennen, löschen");
        manage.setOnAction(event -> showManageMenu(manage));
        demo.ui.fx.ui.Toolbar top = new demo.ui.fx.ui.Toolbar(lists, columnsButton, manage).grow(lists);
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        root.setTop(top);
        root.setCenter(table);
        root.setBottom(status);
        resort.setOnFinished(event -> table.sort());
        layoutSave.setOnFinished(event -> report());
        supplied.values().forEach(column -> supplies.add(column.onChange(() -> Platform.runLater(this::supplyAnew))));
        context.connection().stateProperty().addListener(connectionListener);
        watchlistChanges = context.watchlists().observe(updated -> Platform.runLater(() -> replaceLists(updated)));
        events = workspace.onEvent(this::onEvent);
        context.worker().execute(() -> {
            List<Watchlist> loaded = context.watchlists().all();
            Platform.runLater(() -> replaceLists(loaded));
        });
    }

    @Override public Node node() {
        return root;
    }

    /** Current layout of this view. */
    public WatchlistSettings settings() {
        return settings;
    }

    /** Apply a layout from the workspace; echoes of this view's own changes are ignored. */
    public void applySettings(WatchlistSettings updated) {
        if (updated == null) return;
        int echo = pendingSettings.indexOf(updated);
        if (echo >= 0) {
            pendingSettings.subList(0, echo + 1).clear();
            return;
        }
        // Nothing new for the workspace: this view may be ahead of it by a choice not yet reported.
        if (updated.equals(settings) || updated.equals(known)) return;
        settings = updated;
        known = updated;
        layoutSave.stop();
        applying = true;
        try {
            fit.reload();
            applySort();
            if (updated.watchlistId() != null && (shown == null || !shown.id().equals(updated.watchlistId()))) {
                lists.getItems().stream().filter(list -> list.id().equals(updated.watchlistId())).findFirst()
                        .ifPresent(lists::setValue);
            }
            rebuildTree();
        } finally {
            applying = false;
        }
    }

    /** Menu entries for the panel frame: column choice and reset. */
    public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>(List.of(fit.menu(), new SeparatorMenuItem()));
        items.addAll(exportOptions());
        return items;
    }

    /** CSV export and print of the shown watchlist as displayed; in the row menu and the panel's options menu. */
    public List<MenuItem> exportOptions() {
        Supplier<String> name = () -> shown == null ? "Watchlist" : "Watchlist " + shown.name();
        return List.of(
                ExportActions.item("Als CSV exportieren …", () -> demo.ui.fx.export.CsvExportDialog.export(
                        ExportActions.window(table), name.get(), selectedEntries().size(), this::exportTable)),
                ExportActions.item("Drucken …", () -> {
                    String title = name.get();
                    CsvTable data = exportTable(false);
                    demo.ui.fx.export.PrintPreview.show(ExportActions.window(table), title,
                            area -> demo.ui.fx.export.PrintPages.table(title, data, area));
                }));
    }

    /** The chosen columns in their order, those without room included, and entries in display order; raw values, not German display text. */
    CsvTable exportTable(boolean selectionOnly) {
        List<QuoteColumn> visible = new ArrayList<>();
        fit.wanted().forEach(column -> visible.add((QuoteColumn) column.getUserData()));
        boolean grouped = shown != null && !shown.groups().isEmpty();
        List<String> headers = new ArrayList<>();
        if (grouped) headers.add("Gruppe");
        for (QuoteColumn quote : visible) headers.add(quote.label());
        List<Row> entries = new ArrayList<>();
        if (selectionOnly) {
            entries.addAll(selectedEntries());
        } else {
            for (TreeItem<Row> child : table.getRoot().getChildren()) {
                if (child.getValue() != null && child.getValue().isGroup()) {
                    for (TreeItem<Row> leaf : child.getChildren()) entries.add(leaf.getValue());
                } else if (child.getValue() != null) {
                    entries.add(child.getValue());
                }
            }
        }
        List<List<String>> data = new ArrayList<>();
        for (Row row : entries) {
            List<String> line = new ArrayList<>();
            if (grouped) line.add(row.entry().group());
            for (QuoteColumn quote : visible) {
                Cell cell = row.cell(quote).get();
                line.add(demo.ui.fx.export.TableData.text(cell == null ? null : cell.raw()));
            }
            data.add(line);
        }
        return new CsvTable(headers, data);
    }

    // ── Settings ───────────────────────────────────────────────

    /** Change this view's settings and report them to the workspace. */
    private void change(UnaryOperator<WatchlistSettings> update) {
        if (applying) return;
        WatchlistSettings next = update.apply(settings);
        if (next.equals(settings)) return;
        settings = next;
        report();
    }

    private void report() {
        layoutSave.stop();
        if (settings.equals(known)) return;
        known = settings;
        pendingSettings.add(settings);
        if (pendingSettings.size() > 32) pendingSettings.remove(0);
        onSettingsChanged.accept(settings);
    }

    /** The table's part of the settings; a width is only kept when the user has set it himself. */
    private final class Layout implements ColumnMemory.Store {
        @Override public ColumnMemory.Layout load() {
            List<String> order = new ArrayList<>();
            Map<String, Double> widths = new HashMap<>();
            Set<String> hidden = new LinkedHashSet<>(), asked = new LinkedHashSet<>();
            for (ColumnLayout layout : settings.columns()) {
                QuoteColumn quote = QuoteColumn.parse(layout.id()).orElseThrow();
                String name = COLUMN_ID + quote.id();
                order.add(name);
                if (quote != QuoteColumn.NAME && Math.abs(layout.width() - quote.defaultWidth()) > 0.5) widths.put(name, layout.width());
                if (layout.visible() && !quote.defaultVisible()) asked.add(name);
                if (!layout.visible() && quote.defaultVisible()) hidden.add(name);
            }
            List<ColumnMemory.Sort> sort = QuoteColumn.parse(settings.sortColumn())
                    .map(quote -> List.of(new ColumnMemory.Sort(COLUMN_ID + quote.id(), !settings.sortAscending()))).orElse(List.of());
            return new ColumnMemory.Layout(order, widths, hidden, asked, sort);
        }

        @Override public void save(ColumnMemory.Layout layout) {
            Set<QuoteColumn> order = new LinkedHashSet<>();
            for (String name : layout.order()) QuoteColumn.parse(name.substring(COLUMN_ID.length())).ifPresent(order::add);
            order.addAll(List.of(QuoteColumn.values()));
            List<ColumnLayout> next = new ArrayList<>();
            for (QuoteColumn quote : order) {
                String name = COLUMN_ID + quote.id();
                boolean visible = layout.shown().contains(name) || quote.defaultVisible() && !layout.hidden().contains(name);
                next.add(new ColumnLayout(quote.id(), visible || !quote.hideable(), layout.widths().getOrDefault(name, quote.defaultWidth())));
            }
            settings = settings.withColumns(next);
            // A dragged divider says something new with every move of the mouse.
            layoutSave.playFromStart();
        }
    }

    /** Bring the sorting in line with the settings. */
    private void applySort() {
        Optional<TreeTableColumn<Row, Cell>> sorted = QuoteColumn.parse(settings.sortColumn()).map(columns::get).filter(fit::isWanted);
        // Sort only when the order really changed: a re-sort while a group folds around a selected
        // entry makes JavaFX fail the selection update, and the folded group would not be stored.
        boolean resort = false;
        if (sorted.isPresent()) {
            TreeTableColumn<Row, Cell> column = sorted.get();
            TreeTableColumn.SortType type = settings.sortAscending()
                    ? TreeTableColumn.SortType.ASCENDING : TreeTableColumn.SortType.DESCENDING;
            if (column.getSortType() != type) {
                column.setSortType(type);
                resort = true;
            }
            if (!table.getSortOrder().equals(List.of(column))) {
                table.getSortOrder().setAll(List.of(column));
                resort = true;
            }
        } else if (!table.getSortOrder().isEmpty()) {
            table.getSortOrder().clear();
            resort = true;
        }
        if (resort) table.sort();
    }

    private void captureSort() {
        if (applying) return;
        if (table.getSortOrder().isEmpty()) {
            change(current -> current.withSort(null, true));
            return;
        }
        TreeTableColumn<Row, ?> column = table.getSortOrder().get(0);
        QuoteColumn quote = (QuoteColumn) column.getUserData();
        boolean ascending = column.getSortType() == TreeTableColumn.SortType.ASCENDING;
        change(current -> current.withSort(quote.id(), ascending));
    }

    // ── Table ──────────────────────────────────────────────────

    private TableColumns configureTable() {
        table.setId("watchlist-entries");
        table.setShowRoot(false);
        table.setRoot(new TreeItem<>());
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setSortMode(TreeSortMode.ALL_DESCENDANTS);
        table.setPlaceholder(empty);
        table.setTableMenuButtonVisible(false);
        for (QuoteColumn quote : QuoteColumn.values()) {
            if (!quote.supplied() || supplied.containsKey(quote)) columns.put(quote, column(quote));
        }
        table.setTreeColumn(columns.get(QuoteColumn.NAME));
        table.setRowFactory(ignored -> row());
        // Entries go into any instrument-bound window by drag-and-drop; group rows do not drag.
        demo.ui.fx.dnd.InstrumentDrag.source(table, () -> singleSelected().map(WatchlistExplorer::transfer));
        demo.ui.fx.dnd.InstrumentDrag.target(table, this::add);
        table.setSortPolicy(ignored -> {
            sortTree();
            return true;
        });
        table.getSortOrder().addListener((ListChangeListener<TreeTableColumn<Row, ?>>) change -> captureSort());
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, item) -> {
            updateStatus();
            if (restoringSelection || item == null || item.getValue() == null || item.getValue().isGroup()) return;
            if (table.isFocused() && table.getSelectionModel().getSelectedItems().size() == 1) select(item.getValue());
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DELETE) removeSelected();
            if (event.getCode() == KeyCode.ENTER) singleSelected().ifPresent(this::select);
        });
        AdvisorMay.pick(table, () -> singleSelected().ifPresent(this::select));
        table.getColumns().setAll(columns.values());
        TableColumns fitted = TableColumns.of(table, new Layout()).fills(columns.get(QuoteColumn.NAME))
                .always(of(QuoteColumn.LAST, QuoteColumn.CHANGE_PERCENT))
                .optional(of(QuoteColumn.CHANGE, QuoteColumn.ALERT, QuoteColumn.TIME, QuoteColumn.BID, QuoteColumn.ASK, QuoteColumn.SPREAD,
                        QuoteColumn.HIGH, QuoteColumn.LOW, QuoteColumn.PREVIOUS_CLOSE, QuoteColumn.OPEN, QuoteColumn.VOLUME,
                        QuoteColumn.BID_SIZE, QuoteColumn.ASK_SIZE, QuoteColumn.EXCHANGE, QuoteColumn.VENUE, QuoteColumn.WKN,
                        QuoteColumn.ISIN, QuoteColumn.CURRENCY));
        columns.forEach((quote, column) -> {
            fitted.explain(column, quote.description());
            if (quote.kind() != QuoteColumn.Kind.TEXT) fitted.numbers(column);
            if (!quote.defaultVisible()) fitted.offAtFirst(column);
        });
        return fitted.install();
    }

    /** The columns of these values, as far as there are any. */
    private TreeTableColumn<?, ?>[] of(QuoteColumn... quotes) {
        return java.util.Arrays.stream(quotes).map(columns::get).filter(Objects::nonNull).toArray(TreeTableColumn[]::new);
    }

    private TreeTableColumn<Row, Cell> column(QuoteColumn quote) {
        TreeTableColumn<Row, Cell> column = new TreeTableColumn<>(quote.label());
        column.setUserData(quote);
        column.setId(COLUMN_ID + quote.id());
        column.setCellValueFactory(cell -> cell.getValue().getValue() == null ? new ReadOnlyObjectWrapper<>()
                : cell.getValue().getValue().cell(quote));
        column.setComparator(Comparator.comparing(cell -> cell == null ? null : cell.raw(), QuoteColumn::compare));
        column.setCellFactory(ignored -> new QuoteCell(quote));
        column.sortTypeProperty().addListener((observable, oldValue, value) -> {
            if (table.getSortOrder().contains(column)) captureSort();
        });
        return column;
    }

    /** Keep groups in list order and sort only their members; without a sort keep the list order. */
    private void sortTree() {
        List<Row> selected = selectedRows();
        Comparator<TreeItem<Row>> comparator = null;
        if (!table.getSortOrder().isEmpty()) {
            // Not the table's own comparator: reversing it would move missing values to the top.
            TreeTableColumn<Row, ?> column = table.getSortOrder().get(0);
            QuoteColumn quote = (QuoteColumn) column.getUserData();
            Comparator<Object> values = QuoteColumn.order(column.getSortType() == TreeTableColumn.SortType.ASCENDING);
            comparator = (left, right) -> values.compare(raw(left, quote), raw(right, quote));
        }
        Map<ListingId, Integer> order = new HashMap<>();
        if (shown != null) {
            for (int i = 0; i < shown.entries().size(); i++) order.put(shown.entries().get(i).listing().id(), i);
        }
        Comparator<TreeItem<Row>> listOrder = Comparator.comparingInt(item -> item.getValue() == null || item.getValue().isGroup()
                ? Integer.MAX_VALUE : order.getOrDefault(item.getValue().listingId(), Integer.MAX_VALUE));
        Comparator<TreeItem<Row>> effective = comparator == null ? listOrder : comparator.thenComparing(listOrder);
        TreeItem<Row> rootItem = table.getRoot();
        if (rootItem.getChildren().stream().anyMatch(item -> item.getValue() != null && item.getValue().isGroup())) {
            for (TreeItem<Row> group : rootItem.getChildren()) sortChildren(group, effective);
        } else {
            sortChildren(rootItem, effective);
        }
        restoreSelection(selected);
    }

    private static Object raw(TreeItem<Row> item, QuoteColumn quote) {
        if (item.getValue() == null || item.getValue().isGroup()) return null;
        Cell cell = item.getValue().cell(quote).get();
        return cell == null ? null : cell.raw();
    }

    private static void sortChildren(TreeItem<Row> parent, Comparator<TreeItem<Row>> comparator) {
        List<TreeItem<Row>> sorted = new ArrayList<>(parent.getChildren());
        sorted.sort(comparator);
        if (!sorted.equals(parent.getChildren())) parent.getChildren().setAll(sorted);
    }

    private TreeTableRow<Row> row() {
        TreeTableRow<Row> row = new TreeTableRow<>() {
            @Override protected void updateItem(Row item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("quote-group");
                if (!empty && item != null && item.isGroup()) getStyleClass().add("quote-group");
            }
        };
        Tooltip tooltip = new Tooltip();
        tooltip.setOnShowing(event -> tooltip.setText(row.getItem() == null ? "" : row.getItem().tooltip(zone)));
        row.setTooltip(tooltip);
        row.setOnContextMenuRequested(event -> {
            if (row.isEmpty() || row.getItem() == null) return;
            if (!row.isSelected()) table.getSelectionModel().clearAndSelect(row.getIndex());
            ContextMenu menu = row.getItem().isGroup() ? groupMenu(row.getItem().group()) : entryMenu();
            menu.show(row, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        row.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || row.isEmpty() || row.getItem() == null) return;
            if (event.isControlDown() || event.isShiftDown() || event.isShortcutDown()) return;
            // Group rows fold through the control's own double-click and disclosure arrow.
            if (row.getItem().isGroup()) return;
            if (event.getClickCount() == 2) openChart(row.getItem());
            else if (event.getClickCount() == 1) select(row.getItem());
        });
        return row;
    }

    // ── Context menus ──────────────────────────────────────────

    private ContextMenu entryMenu() {
        List<Row> selected = selectedEntries();
        boolean single = selected.size() == 1;
        boolean sorted = !table.getSortOrder().isEmpty();
        MenuItem chart = item("Im neuen Chart zeigen", () -> singleSelected().ifPresent(this::openChart));
        MenuItem order = item("Order vorbereiten", () -> singleSelected().ifPresent(this::order));
        MenuItem up = item("Nach oben", () -> move(-1));
        MenuItem down = item("Nach unten", () -> move(1));
        chart.setDisable(!single);
        order.setDisable(!single);
        up.setDisable(!single || sorted);
        down.setDisable(!single || sorted);
        MenuItem remove = item(single ? "Entfernen" : selected.size() + " Einträge entfernen", this::removeSelected);
        ContextMenu menu = new ContextMenu(chart, order, demo.ui.fx.panel.InstrumentActions.place(), groupAssignment(selected),
                up, down, new SeparatorMenuItem(), remove, new SeparatorMenuItem());
        menu.getItems().addAll(exportOptions());
        demo.ui.fx.panel.InstrumentActions.attach(context.research(), menu, () -> singleSelected().map(row -> {
            demo.ui.fx.dnd.InstrumentTransfer entry = transfer(row);
            return new demo.ui.fx.panel.InstrumentActions.Target(entry.instrument(), entry.listing(), null, PanelKind.WATCHLIST, table);
        }));
        return menu;
    }

    private Menu groupAssignment(List<Row> selected) {
        Menu menu = new Menu("Gruppe zuweisen");
        List<ListingId> ids = selected.stream().map(Row::listingId).toList();
        if (shown != null) {
            for (String group : shown.groups()) menu.getItems().add(item(group, () -> regroup(ids, group)));
        }
        if (!menu.getItems().isEmpty()) menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(item("Neue Gruppe …", () -> ask("Neue Gruppe", "Name der Gruppe", "")
                .ifPresent(name -> regroup(ids, name))));
        MenuItem none = item("Ohne Gruppe", () -> regroup(ids, ""));
        none.setDisable(selected.stream().noneMatch(row -> row.entry().grouped()));
        menu.getItems().add(none);
        return menu;
    }

    private ContextMenu groupMenu(String group) {
        boolean named = !group.isEmpty();
        MenuItem rename = item("Gruppe umbenennen …", () -> ask("Gruppe umbenennen", "Name der Gruppe", group)
                .ifPresent(name -> updateList(list -> list.renameGroup(group, name))));
        MenuItem up = item("Gruppe nach oben", () -> updateList(list -> list.moveGroup(group, -1)));
        MenuItem down = item("Gruppe nach unten", () -> updateList(list -> list.moveGroup(group, 1)));
        MenuItem dissolve = item("Gruppe auflösen", () -> updateList(list -> list.renameGroup(group, "")));
        rename.setDisable(!named);
        up.setDisable(!named);
        down.setDisable(!named);
        dissolve.setDisable(!named);
        MenuItem collapse = item("Alle Gruppen einklappen", () -> setAllExpanded(false));
        MenuItem expand = item("Alle Gruppen ausklappen", () -> setAllExpanded(true));
        return new ContextMenu(rename, up, down, dissolve, new SeparatorMenuItem(), collapse, expand);
    }

    private void setAllExpanded(boolean expanded) {
        for (TreeItem<Row> item : table.getRoot().getChildren()) item.setExpanded(expanded);
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    // ── Actions ────────────────────────────────────────────────

    private List<Row> selectedRows() {
        return table.getSelectionModel().getSelectedItems().stream().filter(Objects::nonNull)
                .map(TreeItem::getValue).filter(Objects::nonNull).toList();
    }

    private List<Row> selectedEntries() {
        return selectedRows().stream().filter(row -> !row.isGroup()).toList();
    }

    private Optional<Row> singleSelected() {
        List<Row> selected = selectedEntries();
        return selected.size() == 1 ? Optional.of(selected.get(0)) : Optional.empty();
    }

    /** The entry as an instrument on its venue, for a drag, a new chart or the linked group. */
    private static demo.ui.fx.dnd.InstrumentTransfer transfer(Row row) {
        return demo.ui.fx.dnd.InstrumentTransfer.of(row.entry().instrumentName(), row.entry().listing(),
                row.entry().isin(), row.entry().wkn());
    }

    /**
     * A click hands the entry to the linked windows and to the order ticket; windows with an instrument of
     * their own or a colour stay as they are.
     */
    private void select(Row row) {
        demo.ui.fx.dnd.InstrumentTransfer entry = transfer(row);
        workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, entry.instrument(), entry.listing()));
    }

    /** Double-click or "Im Chart zeigen": a new, independent chart window on the entry's venue. */
    private void openChart(Row row) {
        demo.ui.fx.dnd.InstrumentTransfer entry = transfer(row);
        workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, entry.instrument(), entry.listing()));
    }

    private void order(Row row) {
        select(row);
        workspace.execute(new WorkspaceCommand.ShowTool(com.aresstack.aitrader.application.workspace.PerspectiveTemplates.ORDER, true));
    }

    private void removeSelected() {
        Watchlist list = shown;
        if (list == null) return;
        for (Row row : selectedEntries()) {
            workspace.execute(new WorkspaceCommand.RemoveFromWatchlist(list.id(), row.listingId().value()));
        }
    }

    /** Something dropped on the list joins it, on the exchange it came with or else on the preferred one. */
    private void add(demo.ui.fx.dnd.InstrumentTransfer dropped) {
        Watchlist list = shown;
        if (list == null) return;
        context.worker().execute(() -> {
            try {
                Optional<Instrument> instrument = dropped.resolved() ? Optional.of(dropped.instrument())
                        : context.overview().search(dropped.instrumentId()).stream().findFirst();
                Optional<Listing> listing = dropped.listing() != null ? Optional.of(dropped.listing()) : instrument
                        .flatMap(value -> context.listingPreference().choose(value, context.overview().listings(value)));
                if (listing.isEmpty()) {
                    workspace.reportFailure("Für „" + dropped.label() + "“ gibt es beim Broker keinen Handelsplatz.");
                    return;
                }
                Instrument value = instrument.orElseThrow();
                Platform.runLater(() -> workspace.execute(new WorkspaceCommand.AddToWatchlist(list.id(), value.name(), listing.get(),
                        value.isin(), value.wkn())));
            } catch (RuntimeException failure) {
                workspace.reportFailure("„" + dropped.label() + "“ konnte nicht hinzugefügt werden: " + InstrumentText.failure(failure));
            }
        });
    }

    private void move(int offset) {
        singleSelected().ifPresent(row -> updateList(list -> list.moveWithinGroup(row.listingId(), offset)));
    }

    private void regroup(List<ListingId> ids, String group) {
        if (ids.isEmpty()) return;
        if (!group.isBlank()) change(current -> current.withGroupCollapsed(group.trim(), false));
        updateList(list -> list.regroup(ids, group));
    }

    /** Change the shown list from its stored state off the FX thread; the observer redraws. */
    private void updateList(UnaryOperator<Watchlist> update) {
        Watchlist list = shown;
        if (list == null) return;
        context.worker().execute(() -> {
            try {
                context.watchlists().update(list.id(), update);
            } catch (RuntimeException failure) {
                workspace.reportFailure(failure.getMessage() == null ? "Watchlist nicht geändert." : failure.getMessage());
            }
        });
    }

    private void createList() {
        ask("Neue Watchlist", "Name der Watchlist", "").ifPresent(name -> context.worker().execute(() -> {
            String id = context.watchlists().create(name).id();
            Platform.runLater(() -> lists.getItems().stream().filter(list -> list.id().equals(id)).findFirst().ifPresent(lists::setValue));
        }));
    }

    private ContextMenu manageMenu() {
        return new ContextMenu(
                item("Neue Watchlist …", this::createList),
                item("Umbenennen …", () -> {
                    Watchlist list = lists.getValue();
                    if (list != null) ask("Watchlist umbenennen", "Name der Watchlist", list.name()).ifPresent(name ->
                            context.worker().execute(() -> context.watchlists().update(list.id(), current -> current.rename(name))));
                }),
                item("Löschen", () -> {
                    Watchlist list = lists.getValue();
                    if (list != null) context.worker().execute(() -> context.watchlists().delete(list.id()));
                }));
    }

    /** Index states are read from the store on the worker, then the menu opens. */
    private void showManageMenu(Button anchor) {
        Optional<IndexWatchlists> service = IndexWatchlistSupport.service(context);
        context.worker().execute(() -> {
            List<IndexWatchlists.PresetState> states;
            try {
                states = service.map(IndexWatchlists::states).orElse(List.of());
            } catch (RuntimeException failure) {
                states = List.of();
            }
            List<IndexWatchlists.PresetState> loaded = states;
            Platform.runLater(() -> {
                if (!closed) manageMenu(service, loaded).show(anchor, Side.BOTTOM, 0, 0);
            });
        });
    }

    private ContextMenu manageMenu(Optional<IndexWatchlists> service, List<IndexWatchlists.PresetState> states) {
        ContextMenu menu = manageMenu();
        if (service.isEmpty()) return menu;
        Menu presets = new Menu("Index-Watchlist hinzufügen");
        for (IndexWatchlists.PresetState state : states) {
            MenuItem item = new MenuItem(presetLabel(state));
            item.setOnAction(event -> synchronize(service.get(), state.preset().name(),
                    target -> target.refreshAndSynchronize(state.preset(), IndexWatchlistSupport.resolver(context))));
            presets.getItems().add(item);
        }
        MenuItem update = new MenuItem("Index-Watchlist aktualisieren");
        Optional<IndexWatchlistLink> link = Optional.ofNullable(lists.getValue()).flatMap(Watchlist::index);
        update.setDisable(link.isEmpty());
        link.ifPresent(value -> update.setOnAction(event -> synchronize(service.get(), value.indexName(),
                target -> target.refreshAndSynchronize(value.indexIsin(), IndexWatchlistSupport.resolver(context)))));
        menu.getItems().addAll(new SeparatorMenuItem(), presets, update);
        return menu;
    }

    private static String presetLabel(IndexWatchlists.PresetState state) {
        String text = state.preset().name();
        if (state.watchlist().isPresent()) text += " · vorhanden, abgleichen";
        return text + state.composition().map(composition -> " · Mitglieder vom " + STAMP.format(composition.collectedAt()))
                .orElse(" · Mitglieder werden erfasst");
    }

    /** Collect the members from the Informer, then create or align the index watchlist; needs the broker. */
    private void synchronize(IndexWatchlists service, String name,
                             java.util.function.Function<IndexWatchlists, IndexWatchlists.SyncResult> action) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für Index-Watchlists mit dem Broker verbinden.");
            return;
        }
        status.setText(name + ": Mitglieder werden erfasst und abgeglichen …");
        context.worker().execute(() -> {
            String message;
            String selectId = null;
            try {
                IndexWatchlists.SyncResult result = action.apply(service);
                message = result.summary();
                selectId = result.watchlist().id();
            } catch (RuntimeException failure) {
                message = name + ": " + (failure.getMessage() == null ? "Abgleich fehlgeschlagen." : failure.getMessage());
            }
            String text = message;
            String id = selectId;
            Platform.runLater(() -> {
                if (closed) return;
                if (id != null) lists.getItems().stream().filter(list -> list.id().equals(id)).findFirst().ifPresent(lists::setValue);
                status.setText(text);
            });
        });
    }

    private Optional<String> ask(String title, String header, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        demo.ui.fx.ui.Dialogs.decorate(dialog);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        return dialog.showAndWait().map(String::trim).filter(value -> !value.isEmpty());
    }

    // ── Lists, rows and subscriptions ──────────────────────────

    private void onEvent(WorkspaceEvent event) {
        if (event instanceof WorkspaceEvent.InstrumentSelected selected
                && WorkspaceState.DEFAULT_GROUP.equals(selected.group())) {
            highlight(selected.selection().listing());
        }
    }

    /** Keep the row of the selected listing highlighted when the selection came from elsewhere. */
    private void highlight(Listing listing) {
        if (listing == null) return;
        Row row = rows.get(listing.id());
        if (row == null || row.item == null) return;
        if (selectedEntries().size() > 1 || table.getSelectionModel().getSelectedItem() == row.item) return;
        restoringSelection = true;
        try {
            table.getSelectionModel().clearSelection();
            table.getSelectionModel().select(row.item);
        } finally {
            restoringSelection = false;
        }
    }

    private void replaceLists(List<Watchlist> updated) {
        if (closed) return;
        Watchlist current = lists.getValue();
        String wanted = current != null ? current.id() : settings.watchlistId();
        replacingLists = true;
        try {
            lists.getItems().setAll(updated);
            Watchlist next = updated.stream().filter(list -> list.id().equals(wanted)).findFirst()
                    .orElse(updated.isEmpty() ? null : updated.get(0));
            lists.setValue(next);
        } finally {
            replacingLists = false;
        }
        showList(lists.getValue());
    }

    /**
     * Show a list. Rows of listings that stay keep their quotes and subscriptions, so regrouping
     * or reordering does not flicker or resubscribe; a different list starts afresh.
     */
    private void showList(Watchlist list) {
        if (list == null || shown == null || !shown.id().equals(list.id())) retireAll();
        shown = list;
        if (list == null) {
            rebuildTree();
            return;
        }
        Map<ListingId, Row> next = new LinkedHashMap<>();
        for (WatchlistEntry entry : list.entries()) {
            Row row = rows.get(entry.listing().id());
            if (row == null) row = new Row(entry);
            else row.entry = entry;
            next.put(entry.listing().id(), row);
        }
        for (Map.Entry<ListingId, Row> previous : rows.entrySet()) {
            if (!next.containsKey(previous.getKey())) retire(previous.getKey());
        }
        rows.clear();
        rows.putAll(next);
        rebuildTree();
        loadMemberships(generation);
        workspace.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(selection -> highlight(selection.listing()));
        if (context.connection().state() == ConnectionController.State.CONNECTED) {
            for (Row row : rows.values()) {
                if (!subscriptions.containsKey(row.listingId())) subscribe(row, generation);
            }
        }
    }

    /** Build the visible tree from the shown list: flat without groups, sections with groups. */
    private void rebuildTree() {
        List<Row> selected = selectedRows();
        // Keep the root: replacing it would make the table drop its sort order.
        TreeItem<Row> rootItem = new TreeItem<>();
        Watchlist list = shown;
        if (list != null) {
            List<String> groups = list.groups();
            if (groups.isEmpty()) {
                for (WatchlistEntry entry : list.entries()) rootItem.getChildren().add(leaf(entry));
            } else {
                Map<String, List<WatchlistEntry>> members = list.entries().stream().collect(
                        Collectors.groupingBy(WatchlistEntry::group, LinkedHashMap::new, Collectors.toList()));
                List<String> sections = new ArrayList<>(groups);
                if (members.containsKey("")) sections.add("");
                for (String group : sections) rootItem.getChildren().add(section(group, members.get(group)));
            }
        }
        if (list == null) empty.show(Icons.STAR, "Du hast noch keine Watchlist.").action("Anlegen", this::createList);
        else empty.show(Icons.STAR, "Diese Watchlist ist noch leer. Zieh einen Wert hierher oder such ihn oben.").action(null, null);
        table.getSelectionModel().clearSelection();
        table.getRoot().getChildren().setAll(rootItem.getChildren());
        table.sort();
        restoreSelection(selected);
        updateStatus();
    }

    private TreeItem<Row> leaf(WatchlistEntry entry) {
        Row row = rows.get(entry.listing().id());
        TreeItem<Row> item = new TreeItem<>(row);
        row.item = item;
        return item;
    }

    private TreeItem<Row> section(String group, List<WatchlistEntry> members) {
        TreeItem<Row> item = new TreeItem<>(new Row(null, group, members.size()));
        for (WatchlistEntry entry : members) item.getChildren().add(leaf(entry));
        item.setExpanded(!settings.collapsedGroups().contains(group));
        item.expandedProperty().addListener((observable, oldValue, expanded) ->
                change(current -> current.withGroupCollapsed(group, !expanded)));
        return item;
    }

    private void restoreSelection(List<Row> selected) {
        if (selected.isEmpty()) return;
        restoringSelection = true;
        try {
            table.getSelectionModel().clearSelection();
            for (Row previous : selected) {
                TreeItem<Row> item = previous.isGroup() ? null : Optional.ofNullable(rows.get(previous.listingId()))
                        .map(row -> row.item).orElse(null);
                if (item != null && isAttached(item)) table.getSelectionModel().select(item);
            }
        } finally {
            restoringSelection = false;
        }
    }

    private boolean isAttached(TreeItem<Row> item) {
        TreeItem<Row> parent = item.getParent();
        while (parent != null && parent != table.getRoot()) parent = parent.getParent();
        return parent == table.getRoot();
    }

    private void updateStatus() {
        Watchlist list = shown;
        if (list == null) {
            status.setText("");
            status.setTooltip(null);
            return;
        }
        int entries = list.entries().size();
        StringBuilder text = new StringBuilder(entries == 1 ? "1 Wert" : entries + " Werte");
        int marked = selectedEntries().size();
        if (marked > 1) text.append(" · ").append(marked).append(" markiert");
        if (context.connection().state() == ConnectionController.State.DISCONNECTED) text.append(" · Kurse nach dem Verbinden");
        status.setText(text.toString());
        status.setTooltip(list.index().map(link -> new Tooltip("Mitglieder des " + link.indexName() + ", Stand "
                + STAMP.format(link.compositionAt()))).orElse(null));
    }

    /** Index memberships of the shown entries for the row tooltips; read from the store on the worker. */
    private void loadMemberships(long version) {
        Optional<IndexWatchlists> service = IndexWatchlistSupport.service(context);
        if (service.isEmpty()) return;
        context.worker().execute(() -> {
            Map<String, List<String>> memberships;
            try {
                memberships = service.get().memberships();
            } catch (RuntimeException failure) {
                return;
            }
            Platform.runLater(() -> {
                if (closed || generation != version) return;
                for (Row row : rows.values()) {
                    row.memberships = memberships.getOrDefault(row.entry.isin().toUpperCase(java.util.Locale.ROOT), List.of());
                }
            });
        });
    }

    /** While resuming, keep the last prices dimmed; any other change rebuilds the subscriptions once. */
    private void connectionChanged(ConnectionController.State state) {
        boolean recovering = state == ConnectionController.State.RECONNECTING;
        demo.ui.fx.connection.StaleData.mark(table, recovering);
        if (recovering) {
            status.setText(demo.ui.fx.connection.StaleData.NOTICE);
            return;
        }
        resubscribeAll();
    }

    private void resubscribeAll() {
        retireAll();
        Watchlist list = shown;
        shown = null;
        showList(list);
    }

    private void subscribe(Row row, long version) {
        ListingId id = row.listingId();
        subscriptions.put(id, PENDING);
        context.worker().execute(() -> {
            try {
                Subscription created = context.overview().subscribeMarketData(row.entry.listing(),
                        value -> Platform.runLater(() -> { if (current(id, version, row)) onQuote(row, value); }),
                        error -> Platform.runLater(() -> {
                            if (current(id, version, row) && !context.connection().isLinkDown()) status.setText(error.getMessage());
                        }));
                Platform.runLater(() -> {
                    if (current(id, version, row)) subscriptions.put(id, created);
                    else context.worker().execute(created::close);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (current(id, version, row)) status.setText(failure.getMessage()); });
            }
        });
    }

    private boolean current(ListingId id, long version, Row row) {
        return !closed && generation == version && rows.get(id) == row;
    }

    private void onQuote(Row row, MarketDataSnapshot snapshot) {
        row.update(snapshot);
        QuoteColumn.parse(settings.sortColumn()).filter(QuoteColumn::live).ifPresent(sorted -> {
            if (resort.getStatus() != javafx.animation.Animation.Status.RUNNING) resort.playFromStart();
        });
    }

    private void supplyAnew() {
        if (closed) return;
        rows.values().forEach(Row::supplyAnew);
        if (QuoteColumn.parse(settings.sortColumn()).filter(QuoteColumn::supplied).isPresent()) table.sort();
    }

    private void retire(ListingId id) {
        Subscription previous = subscriptions.remove(id);
        Row row = rows.get(id);
        if (row != null) row.stopTicks();
        if (previous != null) context.worker().execute(previous::close);
    }

    private void retireAll() {
        generation++;
        for (Row row : rows.values()) row.stopTicks();
        List<Subscription> previous = new ArrayList<>(subscriptions.values());
        subscriptions.clear();
        rows.clear();
        if (!previous.isEmpty()) context.worker().execute(() -> previous.forEach(Subscription::close));
    }

    @Override public void close() {
        report();
        closed = true;
        resort.stop();
        supplies.forEach(Subscription::close);
        events.close();
        watchlistChanges.close();
        context.connection().stateProperty().removeListener(connectionListener);
        retireAll();
    }

    // ── Cells ──────────────────────────────────────────────────

    /** Raw value of one cell plus a short-lived tick direction for highlighting. */
    record Cell(Object raw, int tick) {
    }

    private final class QuoteCell extends TreeTableCell<Row, Cell> {
        private final QuoteColumn quote;

        private QuoteCell(QuoteColumn quote) {
            this.quote = quote;
        }

        @Override protected void updateItem(Cell item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("quote-missing", "price-up", "price-down", "tick-up", "tick-down");
            setGraphic(null);
            Row row = getTableRow() == null ? null : getTableRow().getItem();
            if (empty || row == null) {
                setText(null);
                return;
            }
            if (row.isGroup()) {
                setText(quote == QuoteColumn.NAME ? row.groupLabel() : null);
                return;
            }
            Object raw = item == null ? null : item.raw();
            SuppliedColumn supplier = supplied.get(quote);
            if (supplier != null) {
                supplier.show(this, row.entry(), raw);
                return;
            }
            setText(QuoteFormat.format(quote, raw, zone));
            if (raw == null) getStyleClass().add("quote-missing");
            if (quote.kind() == QuoteColumn.Kind.CHANGE) {
                int direction = QuoteFormat.direction(raw);
                if (direction > 0) getStyleClass().add("price-up");
                if (direction < 0) getStyleClass().add("price-down");
            }
            if (item != null && item.tick() > 0) getStyleClass().add("tick-up");
            if (item != null && item.tick() < 0) getStyleClass().add("tick-down");
        }
    }

    /** One watchlist entry with its latest quote, or a group header. */
    private final class Row {
        private WatchlistEntry entry;
        private final String group;
        private final int count;
        private final Map<QuoteColumn, ReadOnlyObjectWrapper<Cell>> cells = new EnumMap<>(QuoteColumn.class);
        private final PauseTransition tickReset = new PauseTransition(TICK);
        private MarketDataSnapshot snapshot;
        private TreeItem<Row> item;
        private List<String> memberships = List.of();

        private Row(WatchlistEntry entry) {
            this(entry, null, 0);
            tickReset.setOnFinished(event -> clearTicks());
        }

        private Row(WatchlistEntry entry, String group, int count) {
            this.entry = entry;
            this.group = group;
            this.count = count;
        }

        boolean isGroup() {
            return entry == null;
        }

        String group() {
            return group;
        }

        WatchlistEntry entry() {
            return entry;
        }

        ListingId listingId() {
            return entry.listing().id();
        }

        String groupLabel() {
            return (group.isEmpty() ? UNGROUPED_LABEL : group) + " (" + count + ")";
        }

        ReadOnlyObjectWrapper<Cell> cell(QuoteColumn column) {
            return cells.computeIfAbsent(column, key -> new ReadOnlyObjectWrapper<>(isGroup() ? null : new Cell(raw(key), 0)));
        }

        private Object raw(QuoteColumn column) {
            SuppliedColumn supplier = supplied.get(column);
            return supplier == null ? column.value(entry, snapshot) : supplier.value(entry);
        }

        /** Something that does not come with the price has changed. */
        void supplyAnew() {
            for (QuoteColumn column : supplied.keySet()) {
                Cell cell = new Cell(raw(column), 0);
                if (!cell.equals(cell(column).get())) cell(column).set(cell);
            }
        }

        void update(MarketDataSnapshot value) {
            snapshot = value;
            boolean ticked = false;
            for (QuoteColumn column : QuoteColumn.values()) {
                ReadOnlyObjectWrapper<Cell> property = cell(column);
                Object previous = property.get() == null ? null : property.get().raw();
                Object next = raw(column);
                int tick = 0;
                if (TICKING.contains(column) && previous != null && next != null) tick = Integer.signum(QuoteColumn.compare(next, previous));
                ticked |= tick != 0;
                Cell cell = new Cell(next, tick);
                if (!cell.equals(property.get())) property.set(cell);
            }
            if (ticked) tickReset.playFromStart();
        }

        private void clearTicks() {
            for (ReadOnlyObjectWrapper<Cell> property : cells.values()) {
                Cell cell = property.get();
                if (cell != null && cell.tick() != 0) property.set(new Cell(cell.raw(), 0));
            }
        }

        void stopTicks() {
            tickReset.stop();
        }

        String tooltip(ZoneId zone) {
            if (isGroup()) return groupLabel();
            List<String> lines = new ArrayList<>();
            lines.add(entry.instrumentName());
            List<String> ids = new ArrayList<>();
            if (!entry.wkn().isEmpty()) ids.add("WKN " + entry.wkn());
            if (!entry.isin().isEmpty()) ids.add("ISIN " + entry.isin());
            if (!ids.isEmpty()) lines.add(String.join(" · ", ids));
            if (!memberships.isEmpty()) lines.add("Mitglied in: " + String.join(", ", memberships));
            Listing listing = entry.listing();
            lines.add(listing.venue() + (listing.currency().isEmpty() ? "" : " · " + listing.currency()));
            if (snapshot == null) {
                lines.add("Keine Kursdaten");
            } else {
                lines.add("Geld " + format(QuoteColumn.BID, zone) + " / Brief " + format(QuoteColumn.ASK, zone)
                        + " · Spread " + format(QuoteColumn.SPREAD, zone) + " %");
                lines.add("Hoch " + format(QuoteColumn.HIGH, zone) + " · Tief " + format(QuoteColumn.LOW, zone)
                        + " · Vortag " + format(QuoteColumn.PREVIOUS_CLOSE, zone));
                String age = InstrumentText.priceAge(snapshot.quality());
                lines.add("Stand " + format(QuoteColumn.TIME, zone) + (age.isEmpty() ? "" : " · " + age));
            }
            return String.join("\n", lines);
        }

        @Override public String toString() {
            return isGroup() ? groupLabel() : entry.instrumentName();
        }

        private String format(QuoteColumn column, ZoneId zone) {
            return QuoteFormat.format(column, column.value(entry, snapshot), zone);
        }
    }
}
