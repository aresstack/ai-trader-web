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
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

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
import java.util.function.Supplier;

final class WatchlistView extends BorderPane implements AutoCloseable {
    private final MarketOverview overview;
    private final WatchlistStore store;
    private final Consumer<WatchlistEntry> openChart;
    private final Consumer<WatchlistEntry> openOrder;
    private final demo.ui.fx.connection.ConnectionController connection;
    private final ComboBox<Watchlist> lists = new ComboBox<>();
    private final javafx.beans.value.ChangeListener<demo.ui.fx.connection.ConnectionController.State> connectionListener =
            (observable, oldValue, value) -> showList(lists.getValue());
    private final TextField query = new TextField();
    private final ComboBox<Instrument> instruments = new ComboBox<>();
    private final ComboBox<Listing> listings = new ComboBox<>();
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
    private long searchVersion;
    private long listVersion;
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
        Button search = button("Suchen", this::search);
        Button add = button("Hinzufügen", this::addEntry);
        Button remove = button("Entfernen", this::removeEntry);
        Button up = button("↑", () -> moveEntry(-1));
        Button down = button("↓", () -> moveEntry(1));
        Button chart = button("Chart öffnen", this::openSelectedChart);
        Button order = button("Order vorbereiten", this::openSelectedOrder);
        query.setPromptText("Name, ISIN oder WKN");
        query.setOnAction(event -> search());
        instruments.setPromptText("Instrument");
        instruments.setConverter(new StringConverter<Instrument>() {
            @Override public String toString(Instrument value) {
                return value == null ? "" : value.name() + " (" + value.id() + ")";
            }
            @Override public Instrument fromString(String value) { return null; }
        });
        instruments.valueProperty().addListener((observable, oldValue, value) -> selectInstrument(value));
        listings.setPromptText("Handelsplatz");
        lists.valueProperty().addListener((observable, oldValue, value) -> {
            if (!replacingList) showList(value);
        });
        javafx.scene.layout.FlowPane listControls = new javafx.scene.layout.FlowPane(6, 6);
        listControls.getChildren().addAll(lists, create, rename, remove, up, down, chart, order);
        javafx.scene.layout.FlowPane searchControls = new javafx.scene.layout.FlowPane(6, 6);
        searchControls.getChildren().addAll(query, search, instruments, listings, add);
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
        table.getColumns().add(priceColumn("Änderung %", row -> row.change));
        table.getColumns().add(priceColumn("Volumen", row -> row.volume));
        table.getColumns().add(priceColumn("Kurszeit", row -> row.time));
        table.getColumns().add(priceColumn("Qualität", row -> row.quality));
        table.setPlaceholder(new Label("Keine Einträge."));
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

    private void search() {
        String text = query.getText() == null ? "" : query.getText().trim();
        instruments.getItems().clear();
        listings.getItems().clear();
        long request = ++searchVersion;
        if (text.isEmpty()) return;
        status.setText("Suche läuft …");
        submit(request, () -> overview.search(text), values -> {
            if (request != searchVersion) return;
            instruments.getItems().setAll(values);
            if (values.isEmpty()) status.setText("Keine Instrumente gefunden.");
            else SelectionDefaults.instrument(values, text).ifPresent(instruments::setValue);
        });
    }

    private void selectInstrument(Instrument instrument) {
        long request = ++searchVersion;
        listings.getItems().clear();
        if (instrument == null) return;
        status.setText("Handelsplätze werden geladen …");
        submit(request, () -> overview.listings(instrument), values -> {
            if (request != searchVersion) return;
            listings.getItems().setAll(values);
            if (values.isEmpty()) status.setText("Keine Handelsplätze gefunden.");
            else {
                SelectionDefaults.listing(values, SelectionDefaults.preferredExchange()).ifPresent(listings::setValue);
                status.setText("Handelsplatz ausgewählt; Auswahl kann geändert werden.");
            }
        });
    }

    private void addEntry() {
        Watchlist selected = lists.getValue();
        Instrument instrument = instruments.getValue();
        Listing listing = listings.getValue();
        if (selected == null || instrument == null || listing == null) {
            status.setText("Watchlist, Instrument und Handelsplatz auswählen.");
            return;
        }
        try {
            replace(selected.add(new WatchlistEntry(instrument.name(), listing)));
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

    private <T> void submit(long request, Supplier<T> action, Consumer<T> success) {
        worker.submit(() -> {
            try {
                T value = action.get();
                Platform.runLater(() -> { if (!closed && request == searchVersion) success.accept(value); });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed && request == searchVersion) showError(failure); });
            }
        });
    }

    private void showError(Throwable failure) {
        status.setText(failure.getMessage() == null ? "Vorgang fehlgeschlagen." : failure.getMessage());
    }

    @Override public void close() {
        closed = true;
        connection.stateProperty().removeListener(connectionListener);
        listVersion++;
        searchVersion++;
        retireSubscriptions();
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
            last.set(snapshot.last().map(value -> value.price().toPlainString()).orElse("–"));
            bid.set(snapshot.bid().map(value -> value.price().toPlainString()).orElse("–"));
            ask.set(snapshot.ask().map(value -> value.price().toPlainString()).orElse("–"));
            volume.set(snapshot.dayVolume().map(BigDecimal::toPlainString).orElse("–"));
            time.set(snapshot.last().map(MarketDataSnapshot.Quote::time)
                    .map(value -> java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
                            .withZone(java.time.ZoneId.systemDefault()).format(value)).orElse("–"));
            quality.set(snapshot.quality());
            if (snapshot.last().isPresent() && snapshot.previousClose().isPresent()
                    && snapshot.previousClose().get().signum() != 0) {
                BigDecimal base = snapshot.previousClose().get();
                change.set(snapshot.last().get().price().subtract(base).multiply(BigDecimal.valueOf(100))
                        .divide(base, MathContext.DECIMAL64).stripTrailingZeros().toPlainString());
            } else {
                change.set("–");
            }
        }
    }
}
