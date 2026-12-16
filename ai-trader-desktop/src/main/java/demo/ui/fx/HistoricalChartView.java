package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.util.StringConverter;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class HistoricalChartView extends BorderPane implements AutoCloseable {
    private final MarketOverview overview;
    private final demo.ui.fx.connection.ConnectionController connection;
    private final javafx.beans.value.ChangeListener<demo.ui.fx.connection.ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private final TextField query = new TextField();
    private final ComboBox<Instrument> instruments = new ComboBox<>();
    private final ComboBox<Listing> listings = new ComboBox<>();
    private final ComboBox<ChartRange> ranges = new ComboBox<>();
    private final ComboBox<AggregationPeriod> periods = new ComboBox<>();
    private boolean updatingPeriods;
    private boolean settingSelection;
    private final CandleChart chart = new CandleChart();
    private final Label status = new Label("Instrument suchen und Handelsplatz wählen.");
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "historical-chart");
        thread.setDaemon(true);
        return thread;
    });
    private long version;
    private boolean closed;
    private com.aresstack.aitrader.application.port.Subscription historySubscription;

    HistoricalChartView(MarketOverview overview, demo.ui.fx.connection.ConnectionController connection) {
        this.overview = overview;
        this.connection = connection;
        connection.stateProperty().addListener(connectionListener);
        query.setId("chart-query");
        instruments.setId("chart-instruments");
        listings.setId("chart-listings");
        ranges.setId("chart-ranges");
        periods.setId("chart-periods");
        status.setId("chart-status");
        query.setPromptText("Name, ISIN oder WKN");
        Button search = new Button("Suchen");
        search.setId("chart-search");
        query.setOnAction(event -> search());
        search.setOnAction(event -> search());
        instruments.setPromptText("Instrument");
        instruments.setConverter(new StringConverter<Instrument>() {
            @Override public String toString(Instrument value) {
                return value == null ? "" : value.name() + " (" + value.id() + ")";
            }
            @Override public Instrument fromString(String value) { return null; }
        });
        instruments.valueProperty().addListener((observable, oldValue, value) -> {
            if (!settingSelection) selectInstrument(value);
        });
        listings.setPromptText("Handelsplatz");
        listings.valueProperty().addListener((observable, oldValue, value) -> {
            if (!settingSelection) selectListing(value);
        });
        ranges.getItems().setAll(ChartRange.values());
        ranges.setValue(ChartRange.THREE_DAYS);
        periods.getItems().setAll(ChartRange.THREE_DAYS.periods());
        periods.setValue(AggregationPeriod.FIVE_MINUTES);
        ranges.valueProperty().addListener((observable, oldValue, value) -> updatePeriods(value));
        periods.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingPeriods && value != null) selectListing(listings.getValue());
        });
        javafx.scene.layout.FlowPane controls = new javafx.scene.layout.FlowPane(6, 6);
        controls.getChildren().addAll(query, search, instruments, listings, ranges, periods);
        setPadding(new Insets(8));
        setTop(controls);
        setCenter(chart);
        setBottom(status);
    }

    private void connectionChanged(demo.ui.fx.connection.ConnectionController.State state) {
        if (state == demo.ui.fx.connection.ConnectionController.State.CONNECTED) {
            if (listings.getValue() != null) selectListing(listings.getValue());
        } else if (state == demo.ui.fx.connection.ConnectionController.State.DISCONNECTED) {
            retireHistory();
            version++;
            chart.setCandles(java.util.Collections.emptyList());
            status.setText("Für historische Daten mit dem Broker verbinden.");
        }
    }

    void openEntry(com.aresstack.aitrader.domain.WatchlistEntry entry) {
        Listing listing = entry.listing();
        Instrument instrument = new Instrument(listing.instrumentId(), entry.instrumentName(),
                listing.venue(), listing.currency(), "", "", listing.priceFactor(),
                java.util.Collections.singletonList(listing.exchangeId()));
        settingSelection = true;
        try {
            query.setText(entry.instrumentName());
            instruments.getItems().setAll(instrument);
            instruments.setValue(instrument);
            listings.getItems().setAll(listing);
            listings.setValue(listing);
        } finally {
            settingSelection = false;
        }
        selectListing(listing);
    }

    void openInstrument(Instrument instrument) {
        settingSelection = true;
        try {
            query.setText(instrument.name());
            instruments.getItems().setAll(instrument);
            instruments.setValue(instrument);
        } finally {
            settingSelection = false;
        }
        selectInstrument(instrument);
    }

    private void search() {
        retireHistory();
        String text = query.getText() == null ? "" : query.getText().trim();
        instruments.getItems().clear();
        listings.getItems().clear();
        chart.setCandles(java.util.Collections.emptyList());
        long request = ++version;
        if (text.isEmpty()) {
            status.setText("Bitte einen Suchbegriff eingeben.");
            return;
        }
        status.setText("Suche läuft …");
        submit(request, () -> overview.search(text), found -> {
            instruments.getItems().setAll(found);
            if (found.isEmpty()) status.setText("Keine Instrumente gefunden.");
            else SelectionDefaults.instrument(found, text).ifPresent(instruments::setValue);
        });
    }

    private void selectInstrument(Instrument instrument) {
        retireHistory();
        listings.getItems().clear();
        chart.setCandles(java.util.Collections.emptyList());
        long request = ++version;
        if (instrument == null) return;
        status.setText("Handelsplätze werden geladen …");
        submit(request, () -> overview.listings(instrument), found -> {
            listings.getItems().setAll(found);
            if (found.isEmpty()) status.setText("Keine Handelsplätze gefunden.");
            else SelectionDefaults.listing(found, SelectionDefaults.preferredExchange()).ifPresent(listings::setValue);
        });
    }

    private void updatePeriods(ChartRange range) {
        if (range == null) return;
        AggregationPeriod previous = periods.getValue();
        updatingPeriods = true;
        try {
            periods.getItems().setAll(range.periods());
            periods.setValue(range.periods().contains(previous) ? previous : range.periods().get(0));
        } finally {
            updatingPeriods = false;
        }
        selectListing(listings.getValue());
    }

    private void selectListing(Listing listing) {
        retireHistory();
        long request = ++version;
        chart.setCandles(java.util.Collections.emptyList());
        if (listing == null) return;
        status.setText("Historie wird geladen …");
        ChartRange selectedRange = ranges.getValue();
        AggregationPeriod selectedPeriod = periods.getValue();
        if (selectedRange == null || selectedPeriod == null) return;
        HistoryRequest range = selectedRange.request(java.time.LocalDate.now(), selectedPeriod);
        executor.submit(() -> {
            try {
                com.aresstack.aitrader.application.port.Subscription created = overview.subscribeHistory(
                        listing, range,
                        value -> Platform.runLater(() -> {
                            if (!closed && version == request) showHistory(value);
                        }),
                        error -> Platform.runLater(() -> {
                            if (!closed && version == request) showError(error);
                        }));
                Platform.runLater(() -> {
                    if (closed || version != request) {
                        Thread cleanup = new Thread(created::close, "chart-subscription-cleanup");
                        cleanup.setDaemon(true);
                        cleanup.start();
                    } else {
                        historySubscription = created;
                    }
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && version == request) showError(failure);
                });
            }
        });
    }

    private void showHistory(HistoricalDataSnapshot snapshot) {
        chart.setCandles(snapshot.candles());
        status.setText(snapshot.candles().isEmpty() ? "Keine historischen Daten."
                : snapshot.candles().size() + " Kerzen · " + ranges.getValue()
                + " · " + snapshot.period() + " · laufende Aktualisierung");
    }

    private void showError(Throwable failure) {
        String message = failure.getMessage();
        status.setText(message == null ? "Abruf fehlgeschlagen." : "Abruf fehlgeschlagen: " + message);
    }

    private void retireHistory() {
        com.aresstack.aitrader.application.port.Subscription previous = historySubscription;
        historySubscription = null;
        if (previous != null) executor.submit(previous::close);
    }

    private <T> void submit(long request, Supplier<T> action, Consumer<T> success) {
        executor.submit(() -> {
            try {
                T result = action.get();
                Platform.runLater(() -> {
                    if (!closed && version == request) success.accept(result);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && version == request) {
                        String message = failure.getMessage();
                        status.setText(message == null ? "Abruf fehlgeschlagen." : "Abruf fehlgeschlagen: " + message);
                    }
                });
            }
        });
    }

    @Override public void close() {
        closed = true;
        connection.stateProperty().removeListener(connectionListener);
        version++;
        retireHistory();
        executor.shutdown();
    }
}
