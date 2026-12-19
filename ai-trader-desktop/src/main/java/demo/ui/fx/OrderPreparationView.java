package demo.ui.fx;

import com.aresstack.aitrader.application.EstimateOrderCosts;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReviewOrderDraft;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Order ticket for preparing and locally reviewing an order draft.
 *
 * <p>Order placement stays disabled. The "Kosten" button only asks the read-only
 * {@link OrderCostPort} for a non-binding preview; any input change discards that preview.
 */
public final class OrderPreparationView extends VBox implements AutoCloseable, TitledView {
    private static final DateTimeFormatter QUOTE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final String BUY_STYLE = "-fx-base: #2e7d32; -fx-font-weight: bold;";
    private static final String SELL_STYLE = "-fx-base: #c62828; -fx-font-weight: bold;";

    private final MarketOverview overview;
    private final ConnectionController connection;
    private final ObservableList<AccountCash> cash;
    private final ReviewOrderDraft reviewer = new ReviewOrderDraft();
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private final ListChangeListener<AccountCash> cashListener = change -> updateEstimate();
    private final javafx.beans.property.ReadOnlyStringWrapper title =
            new javafx.beans.property.ReadOnlyStringWrapper("Order");
    private final InstrumentPicker picker;
    private final ToggleGroup sides = new ToggleGroup();
    private final ToggleButton buy = new ToggleButton("Kauf");
    private final ToggleButton sell = new ToggleButton("Verkauf");
    private final ComboBox<OrderDraft.Type> type = new ComboBox<>();
    private final TextField quantity = new TextField();
    private final TextField limit = new TextField();
    private final TextField stop = new TextField();
    private final DatePicker validUntil = new DatePicker();
    private final Button bid = new Button("Geld –");
    private final Button ask = new Button("Brief –");
    private final Label quote = new Label("Keine Kursdaten.");
    private final Label estimate = new Label();
    private final Label available = new Label();
    private final Label status = new Label();
    private final Label review = new Label();
    private final Label costPreview = new Label();
    private final ScheduledExecutorService costWorker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "order-costs");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService costCalls = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "order-costs-call");
        thread.setDaemon(true);
        return thread;
    });
    private final EstimateOrderCosts costs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "order-preparation");
        thread.setDaemon(true);
        return thread;
    });
    private MarketDataSnapshot lastQuote;
    private Subscription subscription;
    private long quoteVersion;
    private boolean closed;

    /** Shown while no adapter can request broker costs with a confirmed data contract. */
    public static final String NO_COST_PROVIDER =
            "Kostenanfrage beim Anbieter noch nicht freigeschaltet (Datenvertrag nicht bestätigt).";

    OrderPreparationView(MarketOverview overview, ConnectionController connection) {
        this(overview, connection, FXCollections.observableArrayList());
    }

    public OrderPreparationView(MarketOverview overview, ConnectionController connection,
                                ObservableList<AccountCash> cash) {
        this(overview, connection, cash, null);
    }

    public OrderPreparationView(MarketOverview overview, ConnectionController connection,
                                ObservableList<AccountCash> cash, OrderCostPort costPort) {
        this.costs = new EstimateOrderCosts(costPort == null ? OrderCostPort.unavailable(NO_COST_PROVIDER) : costPort,
                preview -> Platform.runLater(() -> showCosts(preview)), costCalls, costWorker, java.time.Duration.ofSeconds(15));
        this.overview = overview;
        this.connection = connection;
        this.cash = cash == null ? FXCollections.observableArrayList() : cash;
        connection.stateProperty().addListener(connectionListener);
        this.cash.addListener(cashListener);
        picker = new InstrumentPicker(overview, "order");
        picker.setOnStatus(status::setText);
        picker.setOnListingSelected(this::selectListing);
        setPadding(new Insets(10));
        setSpacing(8);
        configureSide();
        configureType();
        configureQuoteButtons();
        assignIds();
        Button preview = new Button("Prüfen");
        preview.setTooltip(new Tooltip("Entwurf lokal prüfen; es wird nichts übermittelt"));
        preview.setId("order-preview");
        preview.setDefaultButton(true);
        preview.setOnAction(event -> preview());
        Button send = new Button("Senden");
        send.setDisable(true);
        send.setTooltip(new Tooltip("Orderaufgabe gesperrt, bis das Anfrageformat live verifiziert ist"));
        Button costButton = new Button("Kosten");
        costButton.setId("order-costs-request");
        costButton.setTooltip(new Tooltip("Unverbindliche Kostenvorschau des Anbieters abfragen; es wird keine Order erteilt"));
        costButton.setOnAction(event -> requestCosts());
        costPreview.setId("order-costs");
        costPreview.setWrapText(true);
        costPreview.setVisible(false);
        costPreview.managedProperty().bind(costPreview.visibleProperty());
        costPreview.getStyleClass().add("review-box");
        status.setWrapText(true);
        status.getStyleClass().add("caption");
        quote.setWrapText(true);
        review.setWrapText(true);
        review.setVisible(false);
        review.managedProperty().bind(review.visibleProperty());
        review.getStyleClass().add("review-box");
        HBox quoteButtons = new HBox(6, bid, ask);
        quoteButtons.setAlignment(Pos.CENTER_LEFT);
        quote.getStyleClass().add("caption");
        VBox quoteRow = new VBox(4, quoteButtons, quote);
        HBox actions = new HBox(6, preview, costButton, send);
        getChildren().addAll(picker, quoteRow, new HBox(0, buy, sell), fields(), estimate, available,
                actions, review, costPreview, status);
        watchInputs();
        updateFields();
        updateEstimate();
    }

    @Override public javafx.beans.value.ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    public void openEntry(WatchlistEntry entry) {
        picker.showListing(entry.instrumentName(), entry.listing());
    }

    public void openInstrument(Instrument instrument) {
        picker.showInstrument(instrument);
    }

    public void showSelection(Instrument instrument, Listing listing) {
        if (instrument == null) {
            picker.clear();
            return;
        }
        if (listing != null) picker.showListing(instrument.name(), listing);
        else picker.showInstrument(instrument);
    }

    public void setLinked(boolean linked) {
        picker.setSearchVisible(!linked);
    }

    public void setOnListingChosen(java.util.function.Consumer<Listing> handler) {
        picker.setOnUserListingChange(handler);
    }

    /** Fill the ticket from a command; null fields keep their current value. */
    public void applyDraft(OrderDraft.Side draftSide, OrderDraft.Type draftType, BigDecimal draftQuantity,
                           BigDecimal draftLimit, BigDecimal draftStop, LocalDate draftValidUntil) {
        if (draftSide == OrderDraft.Side.SELL) sell.setSelected(true);
        if (draftSide == OrderDraft.Side.BUY) buy.setSelected(true);
        if (draftType != null) type.setValue(draftType);
        if (draftQuantity != null) quantity.setText(plain(draftQuantity));
        if (draftLimit != null) limit.setText(plain(draftLimit));
        if (draftStop != null) stop.setText(plain(draftStop));
        if (draftValidUntil != null) validUntil.setValue(draftValidUntil);
    }

    private void assignIds() {
        quantity.setId("order-quantity");
        review.setId("order-review");
        limit.setId("order-limit");
        stop.setId("order-stop");
        type.setId("order-type");
        estimate.setId("order-estimate");
        bid.setId("order-bid");
        ask.setId("order-ask");
        buy.setId("order-buy");
        sell.setId("order-sell");
    }

    private void configureSide() {
        buy.setToggleGroup(sides);
        sell.setToggleGroup(sides);
        buy.setUserData(OrderDraft.Side.BUY);
        sell.setUserData(OrderDraft.Side.SELL);
        buy.setPrefWidth(110);
        sell.setPrefWidth(110);
        buy.getStyleClass().add("buy");
        sell.getStyleClass().add("sell");
        buy.setSelected(true);
        sides.selectedToggleProperty().addListener((observable, oldValue, value) -> {
            if (value == null) oldValue.setSelected(true);
            styleSides();
        });
        styleSides();
    }

    private void styleSides() {
        buy.setStyle(buy.isSelected() ? BUY_STYLE : "");
        sell.setStyle(sell.isSelected() ? SELL_STYLE : "");
    }

    private OrderDraft.Side side() {
        return sell.isSelected() ? OrderDraft.Side.SELL : OrderDraft.Side.BUY;
    }

    private void configureType() {
        type.getItems().setAll(OrderDraft.Type.values());
        type.setConverter(new StringConverter<>() {
            @Override public String toString(OrderDraft.Type value) {
                if (value == null) return "";
                return switch (value) {
                    case MARKET -> "Market (Bestens/Billigst)";
                    case LIMIT -> "Limit";
                    case STOP -> "Stop";
                    case STOP_LIMIT -> "Stop-Limit";
                };
            }
            @Override public OrderDraft.Type fromString(String value) { return null; }
        });
        type.setValue(OrderDraft.Type.MARKET);
        type.valueProperty().addListener((observable, oldValue, value) -> updateFields());
        type.setTooltip(new Tooltip("Handelsplatzabhängige Ordertypen (createCaps) sind noch nicht verifiziert."));
    }

    private void configureQuoteButtons() {
        bid.setTooltip(new Tooltip("Geldkurs als Limit übernehmen"));
        ask.setTooltip(new Tooltip("Briefkurs als Limit übernehmen"));
        bid.setOnAction(event -> adoptPrice(lastQuote == null ? Optional.empty() : lastQuote.bid()));
        ask.setOnAction(event -> adoptPrice(lastQuote == null ? Optional.empty() : lastQuote.ask()));
        bid.setDisable(true);
        ask.setDisable(true);
        bid.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        ask.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
    }

    private void adoptPrice(Optional<MarketDataSnapshot.Quote> source) {
        source.ifPresent(value -> {
            if (type.getValue() == OrderDraft.Type.MARKET) type.setValue(OrderDraft.Type.LIMIT);
            if (type.getValue() == OrderDraft.Type.STOP) stop.setText(plain(value.price()));
            else limit.setText(plain(value.price()));
        });
    }

    private GridPane fields() {
        GridPane fields = new GridPane();
        fields.setHgap(8);
        fields.setVgap(6);
        quantity.setPromptText("Stück");
        limit.setPromptText("Limit");
        stop.setPromptText("Stop");
        validUntil.setPromptText("optional");
        fields.addRow(0, new Label("Menge"), quantity);
        fields.addRow(1, new Label("Ordertyp"), type);
        fields.addRow(2, new Label("Limit"), limit);
        fields.addRow(3, new Label("Stop"), stop);
        fields.addRow(4, new Label("Gültig bis"), validUntil);
        return fields;
    }

    private void watchInputs() {
        quantity.textProperty().addListener((observable, oldValue, value) -> inputChanged());
        limit.textProperty().addListener((observable, oldValue, value) -> inputChanged());
        stop.textProperty().addListener((observable, oldValue, value) -> inputChanged());
        sides.selectedToggleProperty().addListener((observable, oldValue, value) -> inputChanged());
        type.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        validUntil.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
    }

    private void inputChanged() {
        review.setVisible(false);
        costs.draftChanged();
        updateEstimate();
    }

    /** Ask the provider for costs of exactly the current draft; never places an order. */
    private void requestCosts() {
        Optional<OrderDraft> draft = draft(true);
        if (draft.isEmpty()) return;
        status.setText("");
        costs.request(draft.get());
    }

    private void showCosts(EstimateOrderCosts.Preview preview) {
        if (closed) return;
        costPreview.setText(OrderCostText.describe(preview));
        costPreview.setVisible(!(preview instanceof EstimateOrderCosts.Preview.NotRequested));
    }

    private void updateFields() {
        OrderDraft.Type selected = type.getValue();
        limit.setDisable(selected != OrderDraft.Type.LIMIT && selected != OrderDraft.Type.STOP_LIMIT);
        stop.setDisable(selected != OrderDraft.Type.STOP && selected != OrderDraft.Type.STOP_LIMIT);
    }

    private void connectionChanged(ConnectionController.State state) {
        if (state == ConnectionController.State.CONNECTED) {
            if (picker.listing() != null) selectListing(picker.listing());
        } else if (state == ConnectionController.State.DISCONNECTED) {
            retireQuote();
            quoteVersion++;
            showQuote(null);
            quote.setText("Nicht verbunden");
        }
    }

    private void selectListing(Listing listing) {
        review.setVisible(false);
        costs.draftChanged();
        retireQuote();
        long version = ++quoteVersion;
        showQuote(null);
        Instrument instrument = picker.instrument();
        title.set(instrument == null ? "Order" : "Order – " + instrument.name());
        if (listing == null) return;
        worker.submit(() -> subscribeQuote(version, listing));
    }

    private void subscribeQuote(long version, Listing listing) {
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
    }

    private void showQuote(MarketDataSnapshot snapshot) {
        lastQuote = snapshot;
        bid.setText("Geld " + snapshot(snapshot == null ? Optional.empty() : snapshot.bid()));
        ask.setText("Brief " + snapshot(snapshot == null ? Optional.empty() : snapshot.ask()));
        bid.setDisable(snapshot == null || snapshot.bid().isEmpty());
        ask.setDisable(snapshot == null || snapshot.ask().isEmpty());
        if (snapshot == null) {
            quote.setText("");
        } else {
            String last = snapshot.last().map(value -> plain(value.price())).orElse("–");
            String time = snapshot.last().map(value -> QUOTE_TIME.format(value.time())).orElse("–");
            quote.setText("Letzter: " + last + " · Kurszeit: " + time + " · Qualität: " + snapshot.quality());
        }
        updateEstimate();
    }

    private static String snapshot(Optional<MarketDataSnapshot.Quote> value) {
        return value.map(quote -> plain(quote.price())
                + (quote.size() == null ? "" : " × " + plain(quote.size()))).orElse("–");
    }

    /** Recompute the live summary below the form without showing validation errors. */
    private void updateEstimate() {
        available.setText(availableText());
        Optional<OrderDraft> draft = draft(false);
        if (draft.isEmpty()) {
            estimate.setText("");
            return;
        }
        ReviewOrderDraft.Review result = reviewer.review(draft.get(), lastQuote, List.copyOf(cash), LocalDate.now());
        estimate.setText(result.estimatedValue()
                .map(value -> "Kurswert ca. " + money(value) + " " + result.currency() + " (ohne Kosten und Steuern)")
                .orElse(""));
    }

    private String availableText() {
        Listing listing = picker.listing();
        if (cash.isEmpty()) return "";
        String currency = listing == null ? "" : listing.currency();
        return cash.stream().filter(entry -> entry.amount() != null && currency.equalsIgnoreCase(entry.currency()))
                .findFirst().map(entry -> "Verfügbares Guthaben: " + money(entry.amount()) + " " + entry.currency())
                .orElse("");
    }

    private void preview() {
        Optional<OrderDraft> draft = draft(true);
        if (draft.isEmpty()) return;
        ReviewOrderDraft.Review result = reviewer.review(draft.get(), lastQuote, List.copyOf(cash), LocalDate.now());
        String instrumentName = picker.instrument() == null
                ? draft.get().listing().instrumentId() : picker.instrument().name();
        review.setText(OrderReviewText.describe(result, instrumentName,
                side -> side == OrderDraft.Side.BUY ? "Kauf" : "Verkauf", type.getConverter()::toString));
        review.setVisible(true);
        status.setText("");
    }

    private Optional<OrderDraft> draft(boolean report) {
        try {
            if (picker.listing() == null) throw new IllegalArgumentException("Handelsplatz auswählen.");
            return Optional.of(new OrderDraft(picker.listing(), side(), type.getValue(),
                    decimal(quantity, "Menge"), limit.isDisabled() ? null : decimal(limit, "Limit"),
                    stop.isDisabled() ? null : decimal(stop, "Stop"), validUntil.getValue()));
        } catch (IllegalArgumentException failure) {
            if (report) status.setText(OrderReviewText.inputError(failure));
            return Optional.empty();
        }
    }

    /** Parse German or plain decimal input such as "1.234,5" or "1234.5". */
    static BigDecimal decimal(TextField field, String label) {
        String text = field.getText() == null ? "" : field.getText().trim();
        if (text.isEmpty()) return null;
        String normalized = text.contains(",") ? text.replace(".", "").replace(',', '.') : text;
        try {
            return new BigDecimal(normalized);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException(label + " ist keine gültige Zahl.");
        }
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String money(BigDecimal value) {
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return format.format(value);
    }

    private void showError(Throwable failure) {
        status.setText(InstrumentText.failure(failure));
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
        cash.removeListener(cashListener);
        quoteVersion++;
        retireQuote();
        costs.close();
        costWorker.shutdown();
        costCalls.shutdown();
        picker.close();
        worker.shutdown();
    }
}
