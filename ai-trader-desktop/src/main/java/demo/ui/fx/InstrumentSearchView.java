package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.search.InstrumentSearchFilter;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.search.FxSearchBar;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.watchlist.StarButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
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
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Instrument search window modelled on the original AiTrader search: blue search bar in the
 * widget title, chart/order/watchlist action columns and an amber highlight bar.
 *
 * <p>Optional filters (search field, instrument type, exchange) open on demand and narrow the
 * hits of the last provider search locally; changing a filter never starts a new provider search.
 */
public final class InstrumentSearchView extends BorderPane implements AutoCloseable {
    /** Navigation targets for a selected search hit. */
    public record Actions(Consumer<Instrument> openChart, Consumer<Instrument> openOrder) {
        public static Actions none() {
            return new Actions(instrument -> { }, instrument -> { });
        }
    }

    private final MarketOverview overview;
    private final Actions actions;
    private ResearchServices services;
    private final FxSearchBar searchBar = new FxSearchBar("Instrument suchen…", "search-bar");
    private final FxSearchBar findBar = new FxSearchBar("Hervorheben…", "find-bar");
    private final TableView<Instrument> results = new TableView<>();
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Label status = new Label();
    private final ToggleIconButton filterToggle = new ToggleIconButton(Icons.FILTER, "Filter: Suchfeld, Typ, Handelsplatz");
    private final CompactComboBox<InstrumentSearchFilter.Field> fieldBox =
            new CompactComboBox<>(InstrumentSearchFilter.Field::label);
    private final CompactComboBox<String> typeBox =
            new CompactComboBox<>(value -> value.isEmpty() ? "Alle Typen" : value);
    private final CompactComboBox<String> exchangeBox =
            new CompactComboBox<>(value -> value.isEmpty() ? "Alle Handelsplätze" : value);
    private final Button resetFilter = new Button("Zurücksetzen");
    private final HBox filterBar = new HBox(6);
    private final Label placeholder = new Label();
    private final Hyperlink placeholderReset = new Hyperlink("Filter zurücksetzen");
    // One worker per request: a slow, overtaken search must not delay a newer one. Requests are
    // never interrupted, because an interrupted broker snapshot can close the shared connection.
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "instrument-search");
        thread.setDaemon(true);
        return thread;
    });
    private String highlight = "";
    private InstrumentSearchFilter filter = InstrumentSearchFilter.NONE;
    private InstrumentSearchResult lastResult;
    private String lastQuery = "";
    private boolean updatingFilterOptions;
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
        configureFilters();
        placeholder.setId("search-placeholder");
        placeholder.setWrapText(true);
        placeholderReset.setId("search-placeholder-reset");
        placeholderReset.setOnAction(event -> resetFilters());
        VBox empty = new VBox(4, placeholder, placeholderReset);
        empty.setAlignment(Pos.CENTER);
        empty.setPadding(new Insets(12));
        results.setPlaceholder(empty);
        updatePlaceholder(null);
        status.setId("search-status");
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
        return List.of(searchBar, filterToggle);
    }

    /** Currently applied filter; the default leaves every hit visible. */
    public InstrumentSearchFilter filter() {
        return filter;
    }

    /** Apply a filter to the current hits without searching again. */
    public void setFilter(InstrumentSearchFilter value) {
        filter = value == null ? InstrumentSearchFilter.NONE : value;
        syncFilterControls();
        render();
    }

    public void search() {
        String text = searchBar.getText() == null ? "" : searchBar.getText().trim();
        long version = ++requestVersion;
        if (pending != null) pending.cancel(false);
        lastResult = null;
        lastQuery = text;
        results.getItems().clear();
        status.setTooltip(null);
        if (text.isEmpty()) {
            progress.setVisible(false);
            status.setText("");
            updatePlaceholder(null);
            return;
        }
        progress.setVisible(true);
        status.setText("");
        placeholder.setText("Suche läuft…");
        placeholderReset.setVisible(false);
        placeholderReset.setManaged(false);
        pending = executor.submit(() -> {
            try {
                InstrumentSearchResult found = overview.findInstruments(text);
                Platform.runLater(() -> showResults(version, text, found));
            } catch (RuntimeException failure) {
                Platform.runLater(() -> showFailure(version, failure));
            }
        });
    }

    private void configureFilters() {
        filterToggle.setId("search-filter-toggle");
        fieldBox.setId("search-filter-field");
        typeBox.setId("search-filter-type");
        exchangeBox.setId("search-filter-exchange");
        resetFilter.setId("search-filter-reset");
        fieldBox.getItems().setAll(InstrumentSearchFilter.Field.values());
        fieldBox.setValue(InstrumentSearchFilter.Field.ALL);
        fieldBox.setTooltip(new Tooltip("Suchbegriff nur in diesem Feld suchen"));
        typeBox.getItems().setAll("");
        typeBox.setValue("");
        typeBox.setTooltip(new Tooltip("Wertpapiertyp"));
        exchangeBox.getItems().setAll("");
        exchangeBox.setValue("");
        exchangeBox.setTooltip(new Tooltip("Handelsplatz"));
        fieldBox.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingFilterOptions && value != null) changeFilter(filter.withField(value));
        });
        typeBox.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingFilterOptions && value != null) changeFilter(filter.withType(value));
        });
        exchangeBox.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingFilterOptions && value != null) changeFilter(filter.withExchange(value));
        });
        resetFilter.setFocusTraversable(false);
        resetFilter.setOnAction(event -> resetFilters());
        filterBar.setId("search-filter-bar");
        filterBar.getStyleClass().addAll("panel-toolbar", "search-filter-bar");
        filterBar.setAlignment(Pos.CENTER_LEFT);
        filterBar.getChildren().setAll(fieldBox, typeBox, exchangeBox, resetFilter);
        // Filters open only on demand; direct input keeps working without them.
        filterBar.visibleProperty().bind(filterToggle.selectedProperty());
        filterBar.managedProperty().bind(filterToggle.selectedProperty());
        setTop(filterBar);
        updateFilterIndicator();
    }

    private void changeFilter(InstrumentSearchFilter value) {
        if (value.equals(filter)) return;
        filter = value;
        updateFilterIndicator();
        render();
    }

    private void resetFilters() {
        setFilter(InstrumentSearchFilter.NONE);
    }

    private void syncFilterControls() {
        updatingFilterOptions = true;
        try {
            fieldBox.setValue(filter.field());
            fillOptions(typeBox, lastResult == null ? List.of()
                    : InstrumentSearchFilter.types(lastResult.instruments()), filter.type());
            fillOptions(exchangeBox, lastResult == null ? List.of()
                    : InstrumentSearchFilter.exchanges(lastResult.instruments()), filter.exchangeId());
        } finally {
            updatingFilterOptions = false;
        }
        updateFilterIndicator();
    }

    /** Offer the values of the current hits and keep a chosen value even if no hit carries it. */
    private static void fillOptions(CompactComboBox<String> box, List<String> values, String selected) {
        List<String> items = new ArrayList<>();
        items.add("");
        items.addAll(values);
        if (!selected.isEmpty() && items.stream().noneMatch(selected::equalsIgnoreCase)) items.add(selected);
        box.getItems().setAll(items);
        box.setValue(items.stream().filter(selected::equalsIgnoreCase).findFirst().orElse(""));
    }

    private void updateFilterIndicator() {
        int active = filter.activeCount();
        filterToggle.getStyleClass().remove("filter-active");
        if (active > 0) filterToggle.getStyleClass().add("filter-active");
        filterToggle.getTooltip().setText(active == 0 ? "Filter: Suchfeld, Typ, Handelsplatz"
                : "Filter: " + active + " aktiv – " + InstrumentText.filterSummary(filter));
        resetFilter.setDisable(active == 0);
    }

    private void configureResults() {
        results.setFixedCellSize(25);
        results.getColumns().add(actionColumn("📈", "Chart öffnen", actions.openChart()));
        results.getColumns().add(actionColumn("📋", "Order vorbereiten", actions.openOrder()));
        TableColumn<Instrument, String> symbol = textColumn("Symbol", Instrument::symbol, 80);
        TableColumn<Instrument, String> name = textColumn("Name", overview::commonName, 240);
        name.setMinWidth(110);
        TableColumn<Instrument, String> wkn = textColumn("WKN", Instrument::wkn, 70);
        wkn.setMinWidth(62);
        TableColumn<Instrument, String> isin = textColumn("ISIN", Instrument::isin, 110);
        TableColumn<Instrument, String> type = textColumn("Typ", Instrument::type, 110);
        TableColumn<Instrument, String> venues = textColumn("Handelsplätze", Instrument::venue, 150);
        results.getColumns().addAll(List.of(symbol, name, wkn, isin, type, venues));
        results.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        // A narrow tool window shows actions, name and WKN; details return once there is room.
        List<TableColumn<Instrument, String>> details = List.of(symbol, isin, type, venues);
        results.widthProperty().addListener((observable, oldValue, width) -> {
            boolean wide = width.doubleValue() >= 640;
            for (TableColumn<Instrument, String> column : details) column.setVisible(wide);
        });
        results.setRowFactory(table -> row());
        // A hit goes into any instrument-bound window by drag-and-drop.
        demo.ui.fx.dnd.InstrumentDrag.source(results, () -> java.util.Optional.ofNullable(
                results.getSelectionModel().getSelectedItem()).map(InstrumentTransfer::of));
        results.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                run(actions.openChart(), results.getSelectionModel().getSelectedItem());
                event.consume();
            }
        });
    }

    /** Offer in the menu of a hit what the program offers for every security: practise, alarm, trade plan, watchlist, advisor. */
    public void attachActions(ResearchServices value) {
        services = value;
    }

    /** A star at every hit: on which lists it stands, and onto them with a click. */
    public void showStars(DesktopContext context, FxWorkspace workspace) {
        TableColumn<Instrument, Instrument> column = pictureColumn();
        column.setCellFactory(ignored -> new TableCell<>() {
            private final StarButton star = new StarButton(context, workspace, () -> getItem() == null ? null : InstrumentTransfer.of(getItem()));
            {
                star.getStyleClass().add("row-star");
            }
            @Override protected void updateItem(Instrument item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : star);
                star.refresh();
            }
        });
        results.getColumns().add(2, column);
    }

    private TableRow<Instrument> row() {
        TableRow<Instrument> row = new TableRow<>();
        ContextMenu menu = new ContextMenu(
                menuItem("Chart öffnen", () -> run(actions.openChart(), row.getItem())),
                menuItem("Order vorbereiten", () -> run(actions.openOrder(), row.getItem())),
                InstrumentActions.place(),
                menuItem("Kennung kopieren", () -> copy(row.getItem().id())),
                menuItem("Details kopieren", () -> copy(InstrumentText.details(row.getItem()))));
        InstrumentActions.attach(services, menu, () -> Optional.ofNullable(row.getItem())
                .map(instrument -> new InstrumentActions.Target(instrument, null, null, PanelKind.SEARCH, this)));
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
        TableColumn<Instrument, Instrument> column = pictureColumn();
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

    private static TableColumn<Instrument, Instrument> pictureColumn() {
        TableColumn<Instrument, Instrument> column = new TableColumn<>("");
        column.setMinWidth(28);
        column.setPrefWidth(28);
        column.setMaxWidth(28);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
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
        // A cancelled or overtaken request must not replace the hits of a newer one.
        if (closed || version != requestVersion) return;
        progress.setVisible(false);
        lastQuery = query;
        lastResult = found;
        syncFilterControls();
        render();
    }

    /** Show the last provider hits through the current filter. */
    private void render() {
        if (lastResult == null) return;
        InstrumentSearchFilter.Outcome outcome = filter.apply(lastResult, lastQuery);
        Instrument selected = results.getSelectionModel().getSelectedItem();
        results.getItems().setAll(outcome.instruments());
        if (selected != null && outcome.instruments().contains(selected)) {
            results.getSelectionModel().select(selected);
        } else {
            SelectionDefaults.instrument(outcome.instruments(), lastQuery).ifPresent(results.getSelectionModel()::select);
        }
        status.setText(InstrumentText.hitCount(outcome));
        String missing = InstrumentText.missingHits(lastResult);
        status.setTooltip(missing.isEmpty() ? null : new Tooltip(missing));
        updatePlaceholder(outcome);
    }

    private void updatePlaceholder(InstrumentSearchFilter.Outcome outcome) {
        String text;
        boolean offerReset = false;
        if (outcome == null) {
            text = "Name, WKN, ISIN oder Symbol eingeben.";
        } else if (outcome.filteredOut()) {
            int checked = outcome.checked();
            text = (checked == 1 ? "Der geladene Treffer passt" : "Keiner der " + checked + " geladenen Treffer passt")
                    + " zu den Filtern (" + InstrumentText.filterSummary(outcome.filter()) + ").";
            offerReset = true;
        } else if (outcome.checked() == 0 && outcome.unchecked() > 0) {
            text = "Es gibt Treffer, aber der Broker liefert keine Angaben dazu.";
        } else {
            text = "Keine Treffer für „" + lastQuery + "“.";
        }
        placeholder.setText(text);
        placeholderReset.setVisible(offerReset);
        placeholderReset.setManaged(offerReset);
    }

    private void showFailure(long version, RuntimeException failure) {
        if (closed || version != requestVersion) return;
        progress.setVisible(false);
        status.setText(InstrumentText.failure(failure));
        placeholder.setText("Suche fehlgeschlagen.");
    }

    @Override public void close() {
        closed = true;
        requestVersion++;
        if (pending != null) pending.cancel(false);
        executor.shutdown();
    }
}
