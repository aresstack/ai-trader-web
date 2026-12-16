package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class InstrumentSearchView extends BorderPane implements AutoCloseable {
    private final MarketOverview overview;
    private final java.util.function.Consumer<Instrument> openChart;
    private final TextField query = new TextField();
    private final TableView<Instrument> results = new TableView<>();
    private final Label status = new Label("Suchbegriff eingeben und Enter drücken.");
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "instrument-search");
        thread.setDaemon(true);
        return thread;
    });
    private Future<?> pending;
    private long requestVersion;
    private boolean closed;

    InstrumentSearchView(MarketOverview overview, String initialQuery,
                         java.util.function.Consumer<Instrument> openChart) {
        this.overview = overview;
        this.openChart = openChart;
        results.setId("search-results");
        query.setId("search-query");
        query.setPromptText("Name, ISIN oder WKN");
        query.setText(initialQuery);
        query.setOnAction(event -> search());
        Button searchButton = new Button("Suchen");
        searchButton.setOnAction(event -> search());
        HBox controls = new HBox(6, query, searchButton);
        HBox.setHgrow(query, Priority.ALWAYS);
        configureResults();
        results.setPlaceholder(new Label("Keine Suchergebnisse."));
        setPadding(new Insets(8));
        setTop(controls);
        setCenter(results);
        setBottom(status);
        if (initialQuery != null && !initialQuery.trim().isEmpty()) {
            search();
        }
    }

    private void configureResults() {
        results.getColumns().add(chartColumn());
        results.getColumns().add(column("Name", Instrument::name, 250));
        results.getColumns().add(column("WKN", Instrument::wkn, 80));
        results.getColumns().add(column("ISIN", Instrument::isin, 130));
        results.getColumns().add(column("Kennung", Instrument::id, 135));
        results.getColumns().add(column("Handelsplätze", Instrument::venue, 155));
        results.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        results.setRowFactory(table -> {
            javafx.scene.control.TableRow<Instrument> row = new javafx.scene.control.TableRow<>();
            javafx.scene.control.MenuItem chart = new javafx.scene.control.MenuItem("Chart öffnen");
            chart.setOnAction(event -> showChart(row.getItem()));
            var menu = new javafx.scene.control.ContextMenu(chart);
            row.contextMenuProperty().bind(javafx.beans.binding.Bindings
                    .when(row.emptyProperty()).then((javafx.scene.control.ContextMenu) null).otherwise(menu));
            row.setOnMouseClicked(event -> {
                if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY
                        && event.getClickCount() == 2 && !row.isEmpty()) showChart(row.getItem());
            });
            return row;
        });
        results.setOnKeyPressed(event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ENTER) {
                showChart(results.getSelectionModel().getSelectedItem());
                event.consume();
            }
        });
    }

    private void showChart(Instrument instrument) {
        if (instrument != null) openChart.accept(instrument);
    }

    private TableColumn<Instrument, Instrument> chartColumn() {
        TableColumn<Instrument, Instrument> column = new TableColumn<>("Chart");
        column.setMinWidth(64);
        column.setMaxWidth(64);
        column.setSortable(false);
        column.setCellValueFactory(cell -> new javafx.beans.property.ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(ignored -> new javafx.scene.control.TableCell<>() {
            private final Button button = new Button("Chart");
            {
                button.setTooltip(new javafx.scene.control.Tooltip("Chart öffnen"));
                button.setOnAction(event -> showChart(getItem()));
            }
            @Override protected void updateItem(Instrument item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : button);
            }
        });
        return column;
    }

    private TableColumn<Instrument, String> column(String title,
                                                   java.util.function.Function<Instrument, String> value, double width) {
        TableColumn<Instrument, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setCellFactory(ignored -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setTooltip(empty || item == null || item.isBlank() ? null : new javafx.scene.control.Tooltip(item));
            }
        });
        return column;
    }

    void search() {
        String text = query.getText() == null ? "" : query.getText().trim();
        long version = ++requestVersion;
        if (pending != null) {
            pending.cancel(false);
        }
        results.getItems().clear();
        if (text.isEmpty()) {
            status.setText("Suchbegriff eingeben und Enter drücken.");
            return;
        }
        status.setText("Suche läuft …");
        pending = executor.submit(() -> {
            try {
                List<Instrument> found = overview.search(text);
                Platform.runLater(() -> showResults(version, found));
            } catch (RuntimeException failure) {
                Platform.runLater(() -> showFailure(version, failure));
            }
        });
    }

    private void showResults(long version, List<Instrument> found) {
        if (closed || version != requestVersion) return;
        results.getItems().setAll(found);
        SelectionDefaults.instrument(found, query.getText()).ifPresent(results.getSelectionModel()::select);
        status.setText(found.size() + (found.size() == 1 ? " Ergebnis" : " Ergebnisse")
                + (found.isEmpty() ? "" : " · Doppelklick öffnet Chart"));
    }

    private void showFailure(long version, RuntimeException failure) {
        if (closed || version != requestVersion) return;
        String message = failure.getMessage();
        status.setText(message == null || message.trim().isEmpty()
                ? "Suche fehlgeschlagen." : "Suche fehlgeschlagen: " + message);
    }

    @Override public void close() {
        closed = true;
        requestVersion++;
        if (pending != null) pending.cancel(false);
        executor.shutdown();
    }
}
