package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class HistoricalChartView extends BorderPane implements AutoCloseable {
    private final MarketOverview overview;
    private final demo.ui.fx.connection.ConnectionController connection;
    private final javafx.beans.value.ChangeListener<demo.ui.fx.connection.ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private final InstrumentPicker picker;
    private final ComboBox<ChartRange> ranges = new ComboBox<>();
    private final ComboBox<AggregationPeriod> periods = new ComboBox<>();
    private boolean updatingPeriods;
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
        picker = new InstrumentPicker(overview, "chart");
        picker.setOnStatus(status::setText);
        picker.setOnListingSelected(this::selectListing);
        ranges.setId("chart-ranges");
        periods.setId("chart-periods");
        status.setId("chart-status");
        ranges.getItems().setAll(ChartRange.values());
        ranges.setValue(ChartRange.THREE_DAYS);
        periods.getItems().setAll(ChartRange.THREE_DAYS.periods());
        periods.setValue(AggregationPeriod.FIVE_MINUTES);
        ranges.valueProperty().addListener((observable, oldValue, value) -> updatePeriods(value));
        periods.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingPeriods && value != null) selectListing(picker.listing());
        });
        javafx.scene.layout.FlowPane controls = new javafx.scene.layout.FlowPane(6, 6);
        controls.getChildren().addAll(picker, ranges, periods);
        setPadding(new Insets(8));
        setTop(controls);
        setCenter(chart);
        setBottom(status);
    }

    private void connectionChanged(demo.ui.fx.connection.ConnectionController.State state) {
        if (state == demo.ui.fx.connection.ConnectionController.State.CONNECTED) {
            if (picker.listing() != null) selectListing(picker.listing());
        } else if (state == demo.ui.fx.connection.ConnectionController.State.DISCONNECTED) {
            retireHistory();
            version++;
            chart.setCandles(java.util.Collections.emptyList());
            status.setText("Für historische Daten mit dem Broker verbinden.");
        }
    }

    void openEntry(com.aresstack.aitrader.domain.WatchlistEntry entry) {
        picker.showListing(entry.instrumentName(), entry.listing());
    }

    void openInstrument(Instrument instrument) {
        picker.showInstrument(instrument);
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
        selectListing(picker.listing());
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

    @Override public void close() {
        closed = true;
        connection.stateProperty().removeListener(connectionListener);
        version++;
        retireHistory();
        picker.close();
        executor.shutdown();
    }
}
