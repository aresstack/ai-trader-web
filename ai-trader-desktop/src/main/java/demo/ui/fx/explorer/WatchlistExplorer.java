package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * Watchlists in the sidebar: selecting a row selects the instrument for group A; entries are
 * added from the search explorer or via commands and persisted through the shared service.
 */
public final class WatchlistExplorer implements ExplorerView {
    private final DesktopContext context;
    private final BorderPane root = new BorderPane();
    private final ComboBox<Watchlist> lists = new demo.ui.fx.ui.CompactComboBox<>();
    private final TableView<Row> table = new TableView<>();
    private final Label status = new Label();
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final Subscription watchlistChanges;
    private final Subscription events;
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, value) -> showList(lists.getValue());
    private long listVersion;
    private boolean closed;
    private boolean replacingLists;

    private final FxWorkspace workspace;

    public WatchlistExplorer(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        lists.setMaxWidth(Double.MAX_VALUE);
        lists.valueProperty().addListener((observable, oldValue, value) -> { if (!replacingLists) showList(value); });
        Button manage = new demo.ui.fx.ui.IconButton(demo.ui.fx.toolwindow.Icons.MORE, "Watchlist anlegen, umbenennen, löschen");
        manage.setOnAction(event -> manageMenu().show(manage, javafx.geometry.Side.BOTTOM, 0, 0));
        lists.setMinWidth(0);
        demo.ui.fx.ui.Toolbar top = new demo.ui.fx.ui.Toolbar(lists, manage).grow(lists);
        configureTable();
        status.getStyleClass().add("panel-status");
        root.setTop(top);
        root.setCenter(table);
        root.setBottom(status);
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

    private void onEvent(WorkspaceEvent event) {
        if (event instanceof WorkspaceEvent.InstrumentSelected selected
                && WorkspaceState.DEFAULT_GROUP.equals(selected.group())) {
            highlight(selected.selection().listing());
        }
    }

    /** Keep the row of the selected listing highlighted when the selection came from elsewhere. */
    private void highlight(Listing listing) {
        if (listing == null) return;
        table.getItems().stream().filter(row -> row.entry.listing().id().equals(listing.id())).findFirst()
                .ifPresent(row -> {
                    if (table.getSelectionModel().getSelectedItem() != row) table.getSelectionModel().select(row);
                });
    }

    private void configureTable() {
        table.setId("watchlist-entries");
        TableColumn<Row, String> instrument = column("Instrument", row -> row.entry.instrumentName());
        instrument.setPrefWidth(96);
        TableColumn<Row, String> venue = column("Börse", row -> row.entry.listing().exchangeId());
        venue.setPrefWidth(48);
        venue.setMinWidth(46);
        venue.setMaxWidth(56);
        TableColumn<Row, String> last = liveColumn("Letzter", row -> row.last);
        last.setPrefWidth(66);
        last.setMinWidth(60);
        demo.ui.fx.export.TableData.exportValue(last, row -> row.lastValue);
        TableColumn<Row, String> change = changeColumn();
        demo.ui.fx.export.TableData.exportValue(change, row -> row.changeValue);
        change.setPrefWidth(48);
        change.setMinWidth(44);
        change.setMaxWidth(60);
        table.getColumns().addAll(List.of(instrument, venue, last, change));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Keine Einträge. Über die Suche (☆) hinzufügen."));
        table.setRowFactory(ignored -> row());
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, row) -> {
            if (row != null && table.isFocused()) select(row);
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DELETE) removeSelected();
            if (event.getCode() == KeyCode.ENTER) selectedRow().ifPresent(this::select);
        });
    }

    private TableRow<Row> row() {
        TableRow<Row> row = new TableRow<>();
        ContextMenu menu = new ContextMenu(
                item("Im Chart zeigen", () -> selectedRow().ifPresent(this::select)),
                item("Order vorbereiten", () -> selectedRow().ifPresent(this::order)),
                new SeparatorMenuItem(),
                item("Nach oben", () -> move(-1)),
                item("Nach unten", () -> move(1)),
                item("Entfernen", this::removeSelected),
                new SeparatorMenuItem());
        menu.getItems().addAll(exportOptions());
        row.contextMenuProperty().bind(Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));
        row.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && !row.isEmpty()) select(row.getItem());
        });
        return row;
    }

    /** CSV export and print of the shown watchlist; in the row menu and the panel's options menu. */
    public List<MenuItem> exportOptions() {
        return demo.ui.fx.export.ExportActions.table(table, () -> {
            Watchlist list = lists.getValue();
            return list == null ? "Watchlist" : "Watchlist " + list.name();
        });
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    private Optional<Row> selectedRow() {
        return Optional.ofNullable(table.getSelectionModel().getSelectedItem());
    }

    private void select(Row row) {
        Listing listing = row.entry.listing();
        Instrument instrument = new Instrument(listing.instrumentId(), row.entry.instrumentName(), listing.venue(),
                listing.currency(), "", "", listing.priceFactor(), List.of(listing.exchangeId()));
        workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing));
        workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.CHART));
    }

    private void order(Row row) {
        select(row);
        workspace.execute(new WorkspaceCommand.ShowTool(com.aresstack.aitrader.application.workspace.PerspectiveTemplates.ORDER, true));
    }

    private void removeSelected() {
        Watchlist list = lists.getValue();
        selectedRow().ifPresent(row -> workspace.execute(
                new WorkspaceCommand.RemoveFromWatchlist(list.id(), row.entry.listing().id().value())));
    }

    private void move(int offset) {
        Watchlist list = lists.getValue();
        Optional<Row> row = selectedRow();
        if (list == null || row.isEmpty()) return;
        int from = list.entries().indexOf(row.get().entry);
        int to = from + offset;
        if (from < 0 || to < 0 || to >= list.entries().size()) return;
        Watchlist moved = list.move(from, to);
        context.worker().execute(() -> context.watchlists().replace(moved));
    }

    private ContextMenu manageMenu() {
        return new ContextMenu(
                item("Neue Watchlist …", () -> ask("Neue Watchlist", "").ifPresent(name ->
                        context.worker().execute(() -> context.watchlists().create(name)))),
                item("Umbenennen …", () -> {
                    Watchlist list = lists.getValue();
                    if (list != null) ask("Watchlist umbenennen", list.name()).ifPresent(name ->
                            context.worker().execute(() -> context.watchlists().replace(list.rename(name))));
                }),
                item("Löschen", () -> {
                    Watchlist list = lists.getValue();
                    if (list != null) context.worker().execute(() -> context.watchlists().delete(list.id()));
                }));
    }

    private Optional<String> ask(String title, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        demo.ui.fx.ui.Dialogs.decorate(dialog);
        dialog.setTitle(title);
        dialog.setHeaderText("Name der Watchlist");
        return dialog.showAndWait().map(String::trim).filter(value -> !value.isEmpty());
    }

    private void replaceLists(List<Watchlist> updated) {
        if (closed) return;
        Watchlist current = lists.getValue();
        replacingLists = true;
        try {
            lists.getItems().setAll(updated);
            Watchlist next = updated.stream().filter(list -> current != null && list.id().equals(current.id()))
                    .findFirst().orElse(updated.isEmpty() ? null : updated.get(0));
            lists.setValue(next);
        } finally {
            replacingLists = false;
        }
        showList(lists.getValue());
    }

    private void showList(Watchlist list) {
        long version = ++listVersion;
        retireSubscriptions();
        table.getItems().clear();
        if (list == null) return;
        for (WatchlistEntry entry : list.entries()) table.getItems().add(new Row(entry));
        workspace.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(selection -> highlight(selection.listing()));
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText(list.entries().size() + " Einträge · für Kurse verbinden");
            return;
        }
        status.setText(list.entries().size() + " Einträge");
        for (Row row : table.getItems()) subscribe(row, version);
    }

    private void subscribe(Row row, long version) {
        context.worker().execute(() -> {
            try {
                Subscription created = context.overview().subscribeMarketData(row.entry.listing(),
                        value -> Platform.runLater(() -> { if (!closed && listVersion == version) row.update(value); }),
                        error -> Platform.runLater(() -> { if (!closed && listVersion == version) status.setText(error.getMessage()); }));
                Platform.runLater(() -> {
                    if (closed || listVersion != version) context.worker().execute(created::close);
                    else subscriptions.add(created);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed && listVersion == version) status.setText(failure.getMessage()); });
            }
        });
    }

    private void retireSubscriptions() {
        List<Subscription> previous = new ArrayList<>(subscriptions);
        subscriptions.clear();
        if (!previous.isEmpty()) context.worker().execute(() -> previous.forEach(Subscription::close));
    }

    private TableColumn<Row, String> column(String title, Function<Row, String> value) {
        TableColumn<Row, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    private TableColumn<Row, String> liveColumn(String title, Function<Row, SimpleStringProperty> value) {
        TableColumn<Row, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> value.apply(cell.getValue()));
        column.setStyle("-fx-alignment: CENTER_RIGHT;");
        return column;
    }

    private TableColumn<Row, String> changeColumn() {
        TableColumn<Row, String> column = liveColumn("%", row -> row.change);
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                getStyleClass().removeAll("price-up", "price-down");
                if (!empty && item != null && item.startsWith("+")) getStyleClass().add("price-up");
                if (!empty && item != null && item.startsWith("-")) getStyleClass().add("price-down");
            }
        });
        return column;
    }

    @Override public void close() {
        closed = true;
        listVersion++;
        events.close();
        watchlistChanges.close();
        context.connection().stateProperty().removeListener(connectionListener);
        retireSubscriptions();
    }

    private static final class Row {
        private final WatchlistEntry entry;
        private final SimpleStringProperty last = new SimpleStringProperty("–");
        private final SimpleStringProperty change = new SimpleStringProperty("–");
        private BigDecimal lastValue;
        private BigDecimal changeValue;

        private Row(WatchlistEntry entry) {
            this.entry = entry;
        }

        private void update(MarketDataSnapshot snapshot) {
            lastValue = snapshot.last().map(value -> value.price()).orElse(null);
            last.set(lastValue == null ? "–" : number(lastValue));
            if (snapshot.last().isPresent() && snapshot.previousClose().isPresent()
                    && snapshot.previousClose().get().signum() != 0) {
                BigDecimal base = snapshot.previousClose().get();
                BigDecimal percent = snapshot.last().get().price().subtract(base).multiply(BigDecimal.valueOf(100))
                        .divide(base, MathContext.DECIMAL64);
                change.set(String.format(Locale.GERMANY, "%+.2f", percent.doubleValue()));
                changeValue = percent.setScale(2, java.math.RoundingMode.HALF_UP);
            } else {
                change.set("–");
                changeValue = null;
            }
        }

        private static String number(BigDecimal value) {
            return new DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
        }
    }
}
