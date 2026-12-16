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

    InstrumentSearchView(MarketOverview overview, String initialQuery) {
        this.overview = overview;
        query.setPromptText("Name, ISIN oder WKN");
        query.setText(initialQuery);
        query.setOnAction(event -> search());
        Button searchButton = new Button("Suchen");
        searchButton.setOnAction(event -> search());
        HBox controls = new HBox(6, query, searchButton);
        HBox.setHgrow(query, Priority.ALWAYS);
        results.getColumns().add(column("Name", value -> value.name()));
        results.getColumns().add(column("ISIN", value -> value.isin()));
        results.getColumns().add(column("WKN", value -> value.wkn()));
        results.getColumns().add(column("Kennung", value -> value.id()));
        results.setPlaceholder(new Label("Keine Suchergebnisse."));
        setPadding(new Insets(8));
        setTop(controls);
        setCenter(results);
        setBottom(status);
        if (initialQuery != null && !initialQuery.trim().isEmpty()) {
            search();
        }
    }

    private TableColumn<Instrument, String> column(String title,
                                                   java.util.function.Function<Instrument, String> value) {
        TableColumn<Instrument, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    private void search() {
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
        status.setText(found.size() + " Ergebnisse");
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
