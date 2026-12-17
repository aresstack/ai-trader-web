package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

final class WatchlistView extends BorderPane implements AutoCloseable {
    private final MarketOverview overview;
    private final WatchlistStore store;
    private final Consumer<WatchlistEntry> openChart;
    private final Consumer<WatchlistEntry> openOrder;
    private final demo.ui.fx.connection.ConnectionController connection;
    private final ComboBox<Watchlist> lists = new ComboBox<>();
    private final javafx.beans.value.ChangeListener<demo.ui.fx.connection.ConnectionController.State> connectionListener =
            (observable, oldValue, value) -> showList(lists.getValue());
    private final InstrumentPicker picker;
    private final TableView<Row> table = new TableView<>();
    private final Label status = new Label("Watchlists werden geladen …");
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "watchlist-worker");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService persistence = Executors.newSingleThreadExecutor(r -> {
        return new Thread(r, "watchlist-storage");
    });
    private final List<Subscription> subscriptions = new ArrayList<>();
    private long listVersion;
    private boolean addWhenListingResolved;
    private boolean addWhenListsLoaded;
    private boolean closed;
    private boolean replacingList;

    WatchlistView(MarketOverview overview, WatchlistStore store,
                  demo.ui.fx.connection.ConnectionController connection,
                  Consumer<WatchlistEntry> openChart, Consumer<WatchlistEntry> openOrder) {
        this.overview = overview;
        this.store = store;
        this.openChart = openChart;
        this.openOrder = openOrder;
        this.connection = connection;
        connection.stateProperty().addListener(connectionListener);
        setPadding(new Insets(8));
        Button create = button("Neu", this::createList);
        Button rename = button("Umbenennen", this::renameList);
        Button add = button("Hinzufügen", this::addEntry);
        Button remove = button("Entfernen", this::removeEntry);
        Button up = button("↑", () -> moveEntry(-1));
        Button down = button("↓", () -> moveEntry(1));
        Button chart = button("Chart öffnen", this::openSelectedChart);
        Button order = button("Order vorbereiten", this::openSelectedOrder);
        picker = new InstrumentPicker(overview, "watchlist");
        picker.setOnStatus(status::setText);
        picker.setOnListingSelected(this::listingResolved);
        lists.valueProperty().addListener((observable, oldValue, value) -> {
            if (!replacingList) showList(value);
        });
        javafx.scene.layout.FlowPane listControls = new javafx.scene.layout.FlowPane(6, 6);
        listControls.getChildren().addAll(lists, create, rename, remove, up, down, chart, order);
        javafx.scene.layout.FlowPane searchControls = new javafx.scene.layout.FlowPane(6, 6);
        searchControls.getChildren().addAll(picker, add);
        setTop(new VBox(6, listControls, searchControls));
        configureTable();
        setCenter(table);
        setBottom(status);
        setDisable(true);
        persistence.submit(() -> {
            try {
                List<Watchlist> loaded = store.load();
                if (loaded.isEmpty()) {
                    loaded = new ArrayList<>(loaded);
                    loaded.add(new Watchlist(UUID.randomUUID().toString(), "Meine Watchlist", Collections.emptyList()));
                    store.save(loaded);
                }
                List<Watchlist> ready = loaded;
                Platform.runLater(() -> {
                    if (closed) return;
                    lists.getItems().setAll(ready);
                    setDisable(false);
                    if (!ready.isEmpty()) lists.getSelectionModel().selectFirst();
                    else status.setText("Mit „Neu“ eine Watchlist anlegen.");
                    if (addWhenListsLoaded && picker.listing() != null) addEntry();
                    addWhenListsLoaded = false;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed) showError(failure); });
            }
        });
    }

    private Button button(String text, Runnable action) {
        Button button = new Button(text);
        button.setOnAction(event -> action.run());
        return button;
    }

    private void configureTable() {
        table.getColumns().add(column("Instrument", row -> row.entry.instrumentName()));
        table.getColumns().add(column("Handelsplatz", row -> row.entry.listing().venue()));
        table.getColumns().add(column("Währung", row -> row.entry.listing().currency()));
        table.getColumns().add(priceColumn("Letzter", row -> row.last));
        table.getColumns().add(priceColumn("Bid", row -> row.bid));
        table.getColumns().add(priceColumn("Ask", row -> row.ask));
        table.getColumns().add(changeColumn());
        table.getColumns().add(priceColumn("Volumen", row -> row.volume));
        table.getColumns().add(priceColumn("Kurszeit", row -> row.time));
        table.getColumns().add(priceColumn("Qualität", row -> row.quality));
        table.setId("watchlist-entries");
        table.setPlaceholder(new Label("Keine Einträge. Instrument suchen und „Hinzufügen“ wählen."));
        table.setRowFactory(ignored -> row());
        table.setOnKeyPressed(event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.DELETE) removeEntry();
            if (event.getCode() == javafx.scene.input.KeyCode.ENTER) openSelectedChart();
        });
    }

    private javafx.scene.control.TableRow<Row> row() {
        javafx.scene.control.TableRow<Row> row = new javafx.scene.control.TableRow<>();
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(
                menuItem("Chart öffnen", this::openSelectedChart),
                menuItem("Order vorbereiten", this::openSelectedOrder),
                new javafx.scene.control.SeparatorMenuItem(),
                menuItem("Nach oben", () -> moveEntry(-1)),
                menuItem("Nach unten", () -> moveEntry(1)),
                menuItem("Entfernen", this::removeEntry));
        row.contextMenuProperty().bind(javafx.beans.binding.Bindings.when(row.emptyProperty())
                .then((javafx.scene.control.ContextMenu) null).otherwise(menu));
        row.setOnMouseClicked(event -> {
            if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY
                    && event.getClickCount() == 2 && !row.isEmpty()) openSelectedChart();
        });
        return row;
    }

    private static javafx.scene.control.MenuItem menuItem(String text, Runnable action) {
        javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    private TableColumn<Row, String> changeColumn() {
        TableColumn<Row, String> column = priceColumn("Änderung %", row -> row.change);
        column.setCellFactory(ignored -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                String style = "";
                if (!empty && item != null && item.startsWith("+")) style = "-fx-text-fill: #2e7d32;";
                if (!empty && item != null && item.startsWith("-")) style = "-fx-text-fill: #c62828;";
                setStyle(style);
            }
        });
        return column;
    }

    private TableColumn<Row, String> column(String title, Function<Row, String> value) {
        TableColumn<Row, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    private TableColumn<Row, String> priceColumn(String title, Function<Row, SimpleStringProperty> value) {
        TableColumn<Row, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> value.apply(cell.getValue()));
        return column;
    }

    private void createList() {
        askName("Neue Watchlist", "").map(String::trim).filter(value -> !value.isEmpty()).ifPresent(name -> {
            Watchlist created = new Watchlist(UUID.randomUUID().toString(), name, Collections.emptyList());
            lists.getItems().add(created);
            lists.setValue(created);
            save();
        });
    }

    private void renameList() {
        Watchlist selected = lists.getValue();
        if (selected == null) return;
        askName("Watchlist umbenennen", selected.name()).map(String::trim)
                .filter(value -> !value.isEmpty()).ifPresent(name -> replace(selected.rename(name)));
    }

    private java.util.Optional<String> askName(String title, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        dialog.setTitle(title);
        dialog.setHeaderText("Name der Watchlist");
        return dialog.showAndWait();
    }

    /** Select the instrument and add its preferred listing once it is known. */
    void addInstrument(Instrument instrument) {
        addWhenListingResolved = true;
        picker.showInstrument(instrument);
    }

    private void listingResolved(Listing listing) {
        if (listing == null || !addWhenListingResolved) return;
        addWhenListingResolved = false;
        if (lists.getValue() == null) {
            addWhenListsLoaded = true;
            return;
        }
        addEntry();
    }

    private void addEntry() {
        Watchlist selected = lists.getValue();
        Instrument instrument = picker.instrument();
        Listing listing = picker.listing();
        if (selected == null || instrument == null || listing == null) {
            status.setText("Watchlist, Instrument und Handelsplatz auswählen.");
            return;
        }
        try {
            replace(selected.add(new WatchlistEntry(instrument.name(), listing)));
            status.setText(instrument.name() + " · " + listing.venue() + " zu „" + selected.name() + "“ hinzugefügt.");
        } catch (IllegalArgumentException duplicate) {
            status.setText("Dieser Handelsplatz steht bereits in der Watchlist.");
        }
    }

    private void openSelectedOrder() {
        Row selected = table.getSelectionModel().getSelectedItem();
        if (selected != null) openOrder.accept(selected.entry);
    }

    private void openSelectedChart() {
        Row selected = table.getSelectionModel().getSelectedItem();
        if (selected != null) openChart.accept(selected.entry);
    }

    private void removeEntry() {
        Watchlist selected = lists.getValue();
        Row row = table.getSelectionModel().getSelectedItem();
        if (selected != null && row != null) replace(selected.remove(row.entry.listing().id()));
    }

    private void moveEntry(int offset) {
        Watchlist selected = lists.getValue();
        Row row = table.getSelectionModel().getSelectedItem();
        if (selected == null || row == null) return;
        int from = selected.entries().indexOf(row.entry);
        int to = from + offset;
        if (from >= 0 && to >= 0 && to < selected.entries().size()) {
            replace(selected.move(from, to));
            table.getSelectionModel().select(to);
        }
    }

    private void replace(Watchlist updated) {
        Watchlist selected = lists.getValue();
        int index = lists.getItems().indexOf(selected);
        if (index < 0) return;
        replacingList = true;
        try {
            lists.getItems().set(index, updated);
            lists.setValue(updated);
        } finally {
            replacingList = false;
        }
        showList(updated);
        save();
    }

    private void save() {
        List<Watchlist> snapshot = new ArrayList<>(lists.getItems());
        persistence.submit(() -> {
            try {
                store.save(snapshot);
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed) showError(failure); });
            }
        });
    }

    private void showList(Watchlist list) {
        long version = ++listVersion;
        retireSubscriptions();
        table.getItems().clear();
        if (list == null) return;
        if (connection.state() != demo.ui.fx.connection.ConnectionController.State.CONNECTED) {
            for (WatchlistEntry entry : list.entries()) table.getItems().add(new Row(entry));
            status.setText("Für Kursdaten mit dem Broker verbinden.");
            return;
        }
        for (WatchlistEntry entry : list.entries()) {
            Row row = new Row(entry);
            table.getItems().add(row);
            worker.submit(() -> {
                try {
                    Subscription created = overview.subscribeMarketData(entry.listing(),
                            value -> Platform.runLater(() -> {
                                if (!closed && listVersion == version) row.update(value);
                            }),
                            error -> Platform.runLater(() -> {
                                if (!closed && listVersion == version) showError(error);
                            }));
                    Platform.runLater(() -> {
                        if (closed || listVersion != version) closeOffThread(created);
                        else subscriptions.add(created);
                    });
                } catch (RuntimeException failure) {
                    Platform.runLater(() -> {
                        if (!closed && listVersion == version) showError(failure);
                    });
                }
            });
        }
        status.setText(list.entries().size() + " Einträge");
    }

    private void retireSubscriptions() {
        List<Subscription> previous = new ArrayList<>(subscriptions);
        subscriptions.clear();
        if (!previous.isEmpty()) worker.submit(() -> previous.forEach(Subscription::close));
    }

    private void closeOffThread(Subscription subscription) {
        Thread thread = new Thread(subscription::close, "watchlist-subscription-cleanup");
        thread.setDaemon(true);
        thread.start();
    }

    private void showError(Throwable failure) {
        status.setText(failure.getMessage() == null ? "Vorgang fehlgeschlagen." : failure.getMessage());
    }

    @Override public void close() {
        closed = true;
        connection.stateProperty().removeListener(connectionListener);
        listVersion++;
        retireSubscriptions();
        picker.close();
        worker.shutdown();
        persistence.shutdown();
    }

    private static final class Row {
        private final WatchlistEntry entry;
        private final SimpleStringProperty last = new SimpleStringProperty("–");
        private final SimpleStringProperty bid = new SimpleStringProperty("–");
        private final SimpleStringProperty ask = new SimpleStringProperty("–");
        private final SimpleStringProperty change = new SimpleStringProperty("–");
        private final SimpleStringProperty volume = new SimpleStringProperty("–");
        private final SimpleStringProperty time = new SimpleStringProperty("–");
        private final SimpleStringProperty quality = new SimpleStringProperty("–");

        private Row(WatchlistEntry entry) { this.entry = entry; }

        private void update(MarketDataSnapshot snapshot) {
            last.set(snapshot.last().map(value -> number(value.price())).orElse("–"));
            bid.set(snapshot.bid().map(value -> number(value.price())).orElse("–"));
            ask.set(snapshot.ask().map(value -> number(value.price())).orElse("–"));
            volume.set(snapshot.dayVolume().map(Row::number).orElse("–"));
            time.set(snapshot.last().map(MarketDataSnapshot.Quote::time)
                    .map(value -> java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
                            .withZone(java.time.ZoneId.systemDefault()).format(value)).orElse("–"));
            quality.set(snapshot.quality());
            change.set(changePercent(snapshot));
        }

        /** Relate the last price to the previous close reported by the provider. */
        private static String changePercent(MarketDataSnapshot snapshot) {
            if (snapshot.last().isEmpty() || snapshot.previousClose().isEmpty()
                    || snapshot.previousClose().get().signum() == 0) return "–";
            BigDecimal base = snapshot.previousClose().get();
            BigDecimal percent = snapshot.last().get().price().subtract(base).multiply(BigDecimal.valueOf(100))
                    .divide(base, MathContext.DECIMAL64);
            return String.format(java.util.Locale.GERMANY, "%+.2f", percent.doubleValue());
        }

        private static String number(BigDecimal value) {
            java.text.DecimalFormat format = new java.text.DecimalFormat("#,##0.######",
                    java.text.DecimalFormatSymbols.getInstance(java.util.Locale.GERMANY));
            return format.format(value);
        }
    }
}
