package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import demo.ui.fx.search.FxSearchBar;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Instrument search window modelled on the original AiTrader search: blue search bar in the
 * widget title, chart/order/watchlist action columns and an amber highlight bar.
 */
public final class InstrumentSearchView extends BorderPane implements AutoCloseable {
    /** Navigation targets for a selected search hit. */
    public record Actions(Consumer<Instrument> openChart, Consumer<Instrument> openOrder,
                   Consumer<Instrument> addToWatchlist) {
        public static Actions none() {
            return new Actions(instrument -> { }, instrument -> { }, instrument -> { });
        }
    }

    private final MarketOverview overview;
    private final Actions actions;
    private final FxSearchBar searchBar = new FxSearchBar("Instrument suchen…", "search-bar");
    private final FxSearchBar findBar = new FxSearchBar("Hervorheben…", "find-bar");
    private final TableView<Instrument> results = new TableView<>();
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Label status = new Label();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "instrument-search");
        thread.setDaemon(true);
        return thread;
    });
    private String highlight = "";
    private Future<?> pending;
    private long requestVersion;
    private boolean closed;

    public InstrumentSearchView(MarketOverview overview, String initialQuery, Actions actions) {
        this.overview = overview;
        this.actions = actions == null ? Actions.none() : actions;
        results.setId("search-results");
        searchBar.getTextField().setId("search-query");
        searchBar.setPrefWidth(260);
        searchBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(searchBar, Priority.ALWAYS);
        searchBar.setText(initialQuery == null ? "" : initialQuery);
        searchBar.setOnSearch(text -> search());
        findBar.setPrefWidth(180);
        findBar.setMaxWidth(220);
        findBar.setOnSearch(text -> applyHighlight(text));
        findBar.getTextField().textProperty().addListener((observable, oldValue, value) -> applyHighlight(value));
        progress.setMaxSize(24, 24);
        progress.setVisible(false);
        configureResults();
        results.setPlaceholder(new Label(""));
        StackPane center = new StackPane(results, progress);
        StackPane.setAlignment(progress, Pos.TOP_RIGHT);
        StackPane.setMargin(progress, new Insets(10));
        HBox bottom = new HBox(8, findBar, status);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setPadding(new Insets(4, 0, 0, 0));
        setPadding(new Insets(0));
        setCenter(center);
        bottom.getStyleClass().add("panel-status");
        setBottom(bottom);
        if (initialQuery != null && !initialQuery.isBlank()) search();
    }

    /** Set the query and run the search. */
    public void search(String text) {
        searchBar.setText(text == null ? "" : text);
        search();
        searchBar.focusAndSelectAll();
    }

    /** Return controls that belong into the widget title bar. */
    public List<Node> toolbarActions() {
        return List.of(searchBar);
    }

    public void search() {
        String text = searchBar.getText() == null ? "" : searchBar.getText().trim();
        long version = ++requestVersion;
        if (pending != null) pending.cancel(false);
        results.getItems().clear();
        status.setTooltip(null);
        if (text.isEmpty()) {
            progress.setVisible(false);
            status.setText("");
            return;
        }
        progress.setVisible(true);
        status.setText("");
        pending = executor.submit(() -> {
            try {
                InstrumentSearchResult found = overview.findInstruments(text);
                Platform.runLater(() -> showResults(version, text, found));
            } catch (RuntimeException failure) {
                Platform.runLater(() -> showFailure(version, failure));
            }
        });
    }

    private void configureResults() {
        results.setFixedCellSize(25);
        results.getColumns().add(actionColumn("📈", "Chart öffnen", actions.openChart()));
        results.getColumns().add(actionColumn("📋", "Order vorbereiten", actions.openOrder()));
        results.getColumns().add(actionColumn("☆", "Zur Watchlist hinzufügen", actions.addToWatchlist()));
        TableColumn<Instrument, String> symbol = textColumn("Symbol", Instrument::symbol, 80);
        TableColumn<Instrument, String> name = textColumn("Name", Instrument::name, 240);
        name.setMinWidth(110);
        TableColumn<Instrument, String> wkn = textColumn("WKN", Instrument::wkn, 70);
        wkn.setMinWidth(62);
        TableColumn<Instrument, String> isin = textColumn("ISIN", Instrument::isin, 110);
        TableColumn<Instrument, String> id = textColumn("Kennung", Instrument::id, 115);
        TableColumn<Instrument, String> type = textColumn("Typ", Instrument::type, 110);
        TableColumn<Instrument, String> venues = textColumn("Handelsplätze", Instrument::venue, 150);
        results.getColumns().addAll(List.of(symbol, name, wkn, isin, id, type, venues));
        results.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        // A narrow tool window shows actions, name and WKN; details return once there is room.
        List<TableColumn<Instrument, String>> details = List.of(symbol, isin, id, type, venues);
        results.widthProperty().addListener((observable, oldValue, width) -> {
            boolean wide = width.doubleValue() >= 640;
            for (TableColumn<Instrument, String> column : details) column.setVisible(wide);
        });
        results.setRowFactory(table -> row());
        results.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                run(actions.openChart(), results.getSelectionModel().getSelectedItem());
                event.consume();
            }
        });
    }

    private TableRow<Instrument> row() {
        TableRow<Instrument> row = new TableRow<>();
        ContextMenu menu = new ContextMenu(
                menuItem("Chart öffnen", () -> run(actions.openChart(), row.getItem())),
                menuItem("Order vorbereiten", () -> run(actions.openOrder(), row.getItem())),
                menuItem("Zur Watchlist hinzufügen", () -> run(actions.addToWatchlist(), row.getItem())),
                new SeparatorMenuItem(),
                menuItem("Kennung kopieren", () -> copy(row.getItem().id())),
                menuItem("Details kopieren", () -> copy(InstrumentText.details(row.getItem()))));
        row.contextMenuProperty().bind(Bindings.when(row.emptyProperty())
                .then((ContextMenu) null).otherwise(menu));
        row.itemProperty().addListener((observable, oldValue, value) ->
                row.setTooltip(value == null ? null : new Tooltip(InstrumentText.details(value))));
        row.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !row.isEmpty()) {
                run(actions.openChart(), row.getItem());
            }
        });
        return row;
    }

    private static MenuItem menuItem(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    private static void run(Consumer<Instrument> action, Instrument instrument) {
        if (instrument != null) action.accept(instrument);
    }

    private static void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
    }

    private TableColumn<Instrument, Instrument> actionColumn(String icon, String tooltip,
                                                            Consumer<Instrument> action) {
        TableColumn<Instrument, Instrument> column = new TableColumn<>("");
        column.setMinWidth(28);
        column.setPrefWidth(28);
        column.setMaxWidth(28);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(ignored -> new TableCell<>() {
            private final Label label = new Label(icon);
            {
                label.getStyleClass().add("table-action");
                label.setStyle("-fx-cursor: hand; -fx-font-size: 13;");
                label.setTooltip(new Tooltip(tooltip));
                label.setOnMouseClicked(event -> {
                    if (event.getButton() == MouseButton.PRIMARY) run(action, getItem());
                    event.consume();
                });
            }
            @Override protected void updateItem(Instrument item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : label);
            }
        });
        return column;
    }

    private TableColumn<Instrument, String> textColumn(String title, Function<Instrument, String> value,
                                                       double width) {
        TableColumn<Instrument, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else if (highlight.isEmpty() || !containsIgnoreCase(item, highlight)) {
                    setText(item);
                    setGraphic(null);
                } else {
                    setText(null);
                    setGraphic(highlighted(item, highlight));
                }
            }
        });
        return column;
    }

    private void applyHighlight(String term) {
        highlight = term == null ? "" : term.trim();
        results.refresh();
    }

    private static boolean containsIgnoreCase(String text, String term) {
        return text.toLowerCase(Locale.ROOT).contains(term.toLowerCase(Locale.ROOT));
    }

    private static TextFlow highlighted(String text, String term) {
        TextFlow flow = new TextFlow();
        String lower = text.toLowerCase(Locale.ROOT);
        String key = term.toLowerCase(Locale.ROOT);
        int index = 0;
        while (index < text.length()) {
            int found = lower.indexOf(key, index);
            if (found < 0) {
                flow.getChildren().add(new Text(text.substring(index)));
                break;
            }
            if (found > index) flow.getChildren().add(new Text(text.substring(index, found)));
            Text match = new Text(text.substring(found, found + term.length()));
            match.setStyle("-fx-font-weight: bold; -fx-fill: #E65100; -fx-underline: true;");
            flow.getChildren().add(match);
            index = found + term.length();
        }
        flow.setMaxHeight(20);
        return flow;
    }

    private void showResults(long version, String query, InstrumentSearchResult found) {
        if (closed || version != requestVersion) return;
        progress.setVisible(false);
        results.getItems().setAll(found.instruments());
        SelectionDefaults.instrument(found.instruments(), query).ifPresent(results.getSelectionModel()::select);
        int count = found.instruments().size();
        String text = count + (count == 1 ? " Ergebnis" : " Ergebnisse");
        String incomplete = InstrumentText.incompleteHint(found);
        status.setText(incomplete.isEmpty() ? text : text + " · " + incomplete);
        status.setTooltip(found.unresolvedIds().isEmpty() ? null
                : new Tooltip("Ohne Details: " + String.join(", ", found.unresolvedIds())));
    }

    private void showFailure(long version, RuntimeException failure) {
        if (closed || version != requestVersion) return;
        progress.setVisible(false);
        status.setText(InstrumentText.failure(failure));
    }

    @Override public void close() {
        closed = true;
        requestVersion++;
        if (pending != null) pending.cancel(false);
        executor.shutdown();
    }
}
