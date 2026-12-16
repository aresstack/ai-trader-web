package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.WatchlistEntry;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class OrderPreparationView extends VBox implements AutoCloseable {
    private final MarketOverview overview;
    private final demo.ui.fx.connection.ConnectionController connection;
    private final javafx.beans.value.ChangeListener<demo.ui.fx.connection.ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private final TextField query = new TextField();
    private final ComboBox<Instrument> instruments = new ComboBox<>();
    private final ComboBox<Listing> listings = new ComboBox<>();
    private final ComboBox<OrderDraft.Side> side = new ComboBox<>();
    private final ComboBox<OrderDraft.Type> type = new ComboBox<>();
    private final TextField quantity = new TextField();
    private final TextField limit = new TextField();
    private final TextField stop = new TextField();
    private final DatePicker validUntil = new DatePicker();
    private final Label quote = new Label("Keine Kursdaten.");
    private final Label status = new Label("Ordervorbereitung: Handelsmöglichkeiten und Kosten sind nicht geprüft.");
    private final Label review = new Label();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "order-preparation");
        thread.setDaemon(true);
        return thread;
    });
    private Subscription subscription;
    private long searchVersion;
    private long quoteVersion;
    private boolean settingSelection;
    private boolean closed;

    OrderPreparationView(MarketOverview overview, demo.ui.fx.connection.ConnectionController connection) {
        this.overview = overview;
        this.connection = connection;
        connection.stateProperty().addListener(connectionListener);
        setPadding(new Insets(10));
        setSpacing(8);
        query.setPromptText("Name, ISIN oder WKN");
        Button search = new Button("Suchen");
        search.setOnAction(event -> search());
        query.setOnAction(event -> search());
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
        side.getItems().setAll(OrderDraft.Side.values());
        side.setConverter(new StringConverter<OrderDraft.Side>() {
            @Override public String toString(OrderDraft.Side value) {
                if (value == null) return "";
                return value == OrderDraft.Side.BUY ? "Kauf" : "Verkauf";
            }
            @Override public OrderDraft.Side fromString(String value) { return null; }
        });
        side.setValue(OrderDraft.Side.BUY);
        type.getItems().setAll(OrderDraft.Type.values());
        type.setConverter(new StringConverter<OrderDraft.Type>() {
            @Override public String toString(OrderDraft.Type value) {
                if (value == null) return "";
                switch (value) {
                    case MARKET: return "Market";
                    case LIMIT: return "Limit";
                    case STOP: return "Stop";
                    case STOP_LIMIT: return "Stop-Limit";
                    default: return value.name();
                }
            }
            @Override public OrderDraft.Type fromString(String value) { return null; }
        });
        type.setValue(OrderDraft.Type.MARKET);
        type.valueProperty().addListener((observable, oldValue, value) -> updateFields());
        updateFields();
        GridPane fields = new GridPane();
        fields.setHgap(8);
        fields.setVgap(6);
        fields.addRow(0, new Label("Richtung"), side);
        fields.addRow(1, new Label("Menge"), quantity);
        fields.addRow(2, new Label("Ordertyp"), type);
        fields.addRow(3, new Label("Limit"), limit);
        fields.addRow(4, new Label("Stop"), stop);
        fields.addRow(5, new Label("Gültig bis (optional)"), validUntil);
        Button preview = new Button("Entwurf prüfen");
        preview.setOnAction(event -> preview());
        status.setWrapText(true);
        quote.setWrapText(true);
        review.setWrapText(true);
        review.setVisible(false);
        review.managedProperty().bind(review.visibleProperty());
        quantity.setId("order-quantity");
        review.setId("order-review");
        preview.setId("order-preview");
        quantity.textProperty().addListener((observable, oldValue, value) -> clearReview());
        limit.textProperty().addListener((observable, oldValue, value) -> clearReview());
        stop.textProperty().addListener((observable, oldValue, value) -> clearReview());
        side.valueProperty().addListener((observable, oldValue, value) -> clearReview());
        type.valueProperty().addListener((observable, oldValue, value) -> clearReview());
        validUntil.valueProperty().addListener((observable, oldValue, value) -> clearReview());
        getChildren().addAll(new HBox(6, query, search), new HBox(6, instruments, listings),
                quote, fields, preview, review, status);
    }

    private void connectionChanged(demo.ui.fx.connection.ConnectionController.State state) {
        if (state == demo.ui.fx.connection.ConnectionController.State.CONNECTED) {
            if (listings.getValue() != null) selectListing(listings.getValue());
        } else if (state == demo.ui.fx.connection.ConnectionController.State.DISCONNECTED) {
            retireQuote();
            quoteVersion++;
            quote.setText("Für Kursdaten mit dem Broker verbinden.");
        }
    }

    void openEntry(WatchlistEntry entry) {
        Listing listing = entry.listing();
        Instrument instrument = new Instrument(listing.instrumentId(), entry.instrumentName(),
                listing.venue(), listing.currency(), "", "", listing.priceFactor(),
                Collections.singletonList(listing.exchangeId()));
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
        searchVersion++;
        selectListing(listing);
    }

    private void updateFields() {
        OrderDraft.Type selected = type.getValue();
        limit.setDisable(selected != OrderDraft.Type.LIMIT && selected != OrderDraft.Type.STOP_LIMIT);
        stop.setDisable(selected != OrderDraft.Type.STOP && selected != OrderDraft.Type.STOP_LIMIT);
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
        listings.getItems().clear();
        long request = ++searchVersion;
        if (instrument == null) return;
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

    private void selectListing(Listing listing) {
        clearReview();
        retireQuote();
        long version = ++quoteVersion;
        quote.setText("Keine Kursdaten.");
        if (listing == null) return;
        worker.submit(() -> {
            try {
                Subscription created = overview.subscribeMarketData(listing,
                        value -> Platform.runLater(() -> {
                            if (!closed && quoteVersion == version) showQuote(value);
                        }),
                        error -> Platform.runLater(() -> {
                            if (!closed && quoteVersion == version) showError(error);
                        }));
                Platform.runLater(() -> {
                    if (closed || quoteVersion != version) closeOffThread(created);
                    else subscription = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && quoteVersion == version) showError(failure);
                });
            }
        });
    }

    private void showQuote(MarketDataSnapshot snapshot) {
        String last = snapshot.last().map(value -> value.price().toPlainString()).orElse("–");
        String bid = snapshot.bid().map(value -> value.price().toPlainString()).orElse("–");
        String ask = snapshot.ask().map(value -> value.price().toPlainString()).orElse("–");
        String time = snapshot.last().map(MarketDataSnapshot.Quote::time)
                .map(value -> DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
                        .withZone(ZoneId.systemDefault()).format(value)).orElse("–");
        quote.setText("Letzter: " + last + " | Bid: " + bid + " | Ask: " + ask
                + " | Kurszeit: " + time + " | Qualität: " + snapshot.quality());
    }

    private void preview() {
        try {
            if (listings.getValue() == null) throw new IllegalArgumentException("Handelsplatz auswählen.");
            OrderDraft draft = new OrderDraft(listings.getValue(), side.getValue(), type.getValue(),
                    decimal(quantity), limit.isDisabled() ? null : decimal(limit),
                    stop.isDisabled() ? null : decimal(stop), validUntil.getValue());
            String instrumentName = instruments.getValue() == null
                    ? draft.listing().instrumentId() : instruments.getValue().name();
            String limitText = draft.limit() == null ? "" : "\nLimit: " + draft.limit().toPlainString();
            String stopText = draft.stop() == null ? "" : "\nStop: " + draft.stop().toPlainString();
            String validity = draft.validUntil() == null ? "nicht angegeben" : draft.validUntil().toString();
            review.setText("Entwurf\n" + instrumentName + " · " + draft.listing().venue()
                    + "\n" + side.getConverter().toString(draft.side()) + " · Menge: "
                    + draft.quantity().toPlainString() + " · " + type.getConverter().toString(draft.type())
                    + limitText + stopText + "\nGültig bis: " + validity);
            review.setVisible(true);
            status.setText("Handelsmöglichkeiten, Orderkosten und Orderaufgabe sind noch nicht verfügbar.");
        } catch (IllegalArgumentException failure) {
            showError(failure);
        }
    }

    private void clearReview() {
        review.setVisible(false);
    }

    private BigDecimal decimal(TextField field) {
        String text = field.getText() == null ? "" : field.getText().trim().replace(',', '.');
        if (text.isEmpty()) return null;
        return new BigDecimal(text);
    }

    private <T> void submit(long request, Supplier<T> operation, Consumer<T> success) {
        worker.submit(() -> {
            try {
                T value = operation.get();
                Platform.runLater(() -> { if (!closed && request == searchVersion) success.accept(value); });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed && request == searchVersion) showError(failure); });
            }
        });
    }

    private void showError(Throwable failure) {
        status.setText(failure.getMessage() == null ? "Vorgang fehlgeschlagen." : failure.getMessage());
    }

    private void retireQuote() {
        Subscription previous = subscription;
        subscription = null;
        if (previous != null) worker.submit(previous::close);
    }

    private void closeOffThread(Subscription value) {
        Thread thread = new Thread(value::close, "order-subscription-cleanup");
        thread.setDaemon(true);
        thread.start();
    }

    @Override public void close() {
        closed = true;
        connection.stateProperty().removeListener(connectionListener);
        searchVersion++;
        quoteVersion++;
        retireQuote();
        worker.shutdown();
    }
}
