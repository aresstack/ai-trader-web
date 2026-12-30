package demo.ui.fx;

import com.aresstack.aitrader.application.EstimateOrderCosts;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.OrderFormRules;
import com.aresstack.aitrader.application.ReviewOrderDraft;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;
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
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.Node;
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
 * {@link OrderCostPort} for a non-binding preview; any input change discards that preview. The offered order types, validities,
 * restrictions and follow-up orders follow the selected venue's {@link OrderCapabilities};
 * conditional fields are only shown when the chosen form needs them.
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
    private final OrderFormRules rules = new OrderFormRules();
    private final OrderCapabilitiesPort capabilitiesPort;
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
    private final TextField trailing = new TextField();
    private final ComboBox<TrailingOffset.Unit> trailingUnit = new ComboBox<>();
    private final ComboBox<OrderDraft.Validity> validity = new ComboBox<>();
    private final ComboBox<OrderDraft.Restriction> restriction = new ComboBox<>();
    private final CheckBox followUp = new CheckBox("Folgeorder nach Ausführung");
    private final ComboBox<OrderDraft.Type> followUpType = new ComboBox<>();
    private final TextField followUpLimit = new TextField();
    private final TextField followUpStop = new TextField();
    private final Label followUpSide = new Label();
    private final Label capabilityNote = new Label();
    private final GridPane fields = new GridPane();
    private final java.util.Map<Node, Node> rowLabels = new java.util.HashMap<>();
    private final Button bid = new Button("Geld –");
    private final Button ask = new Button("Brief –");
    private final Label quote = new Label("Keine Kursdaten.");
    private final Label estimate = new Label();
    private final Label available = new Label();
    private final Label status = new Label();
    private final Label review = new Label();
    private final Label costPreview = new Label();
    private final Button send = new Button("Senden");
    private OrderDesk orderDesk;
    private OrderFlow.Asker orderAsker = new FxOrderAsker(() -> getScene() == null ? null : getScene().getWindow());
    private final Label tradingNote = new Label();
    private final HBox tradingMode = new HBox();
    private final javafx.scene.control.Hyperlink tariffLink = new javafx.scene.control.Hyperlink("Gebührentarif ansehen und bestätigen");
    private com.aresstack.aitrader.application.trading.desk.TradingDesk trading;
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
    private demo.ui.fx.livetrading.LiveTradingView liveTrading;
    private Subscription subscription;
    private long quoteVersion;
    private OrderCapabilities capabilities = OrderCapabilities.unknown("Handelsplatz auswählen.");
    private OrderFormRules.Options options = rules.options(capabilities);
    private boolean closed;

    /** Shown while no adapter can request broker costs with a confirmed data contract. */
    public static final String NO_COST_PROVIDER =
            "Kostenanfrage beim Anbieter noch nicht freigeschaltet (Datenvertrag nicht bestätigt).";

    OrderPreparationView(MarketOverview overview, ConnectionController connection) {
        this(overview, connection, FXCollections.observableArrayList());
    }

    public OrderPreparationView(MarketOverview overview, ConnectionController connection,
                                ObservableList<AccountCash> cash) {
        this(overview, connection, cash, null, null);
    }

    public OrderPreparationView(MarketOverview overview, ConnectionController connection,
                                ObservableList<AccountCash> cash, OrderCostPort costPort) {
        this(overview, connection, cash, costPort, null);
    }

    public OrderPreparationView(MarketOverview overview, ConnectionController connection,
                                ObservableList<AccountCash> cash, OrderCapabilitiesPort capabilities) {
        this(overview, connection, cash, null, capabilities);
    }

    public OrderPreparationView(MarketOverview overview, ConnectionController connection,
                                ObservableList<AccountCash> cash, OrderCostPort costPort,
                                OrderCapabilitiesPort capabilities) {
        this.costs = new EstimateOrderCosts(costPort == null ? OrderCostPort.unavailable(NO_COST_PROVIDER) : costPort,
                preview -> Platform.runLater(() -> showCosts(preview)), costCalls, costWorker, java.time.Duration.ofSeconds(15));
        this.capabilitiesPort = capabilities == null
                ? OrderCapabilitiesPort.unknown("Keine Quelle für Ordermöglichkeiten angebunden.") : capabilities;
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
        configureExtendedFields();
        configureQuoteButtons();
        assignIds();
        Button preview = new Button("Prüfen");
        preview.setTooltip(new Tooltip("Entwurf lokal prüfen; es wird nichts übermittelt"));
        preview.setId("order-preview");
        preview.setDefaultButton(true);
        preview.setOnAction(event -> preview());
        send.setId("order-send");
        send.setDisable(true);
        send.setTooltip(new Tooltip("Orderaufgabe gesperrt"));
        send.setOnAction(event -> send());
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
        capabilityNote.setWrapText(true);
        capabilityNote.getStyleClass().add("caption");
        review.setWrapText(true);
        review.setVisible(false);
        review.managedProperty().bind(review.visibleProperty());
        review.getStyleClass().add("review-box");
        HBox quoteButtons = new HBox(6, bid, ask);
        quoteButtons.setAlignment(Pos.CENTER_LEFT);
        quote.getStyleClass().add("caption");
        VBox quoteRow = new VBox(4, quoteButtons, quote);
        HBox actions = new HBox(6, preview, costButton, send);
        tradingNote.setId("order-trading-note");
        tradingNote.setWrapText(true);
        tradingNote.getStyleClass().add("caption");
        tradingNote.setVisible(false);
        tradingNote.managedProperty().bind(tradingNote.visibleProperty());
        tradingMode.setAlignment(Pos.CENTER_RIGHT);
        tradingMode.managedProperty().bind(tradingMode.visibleProperty());
        tradingMode.setVisible(false);
        tariffLink.setId("order-tariff-open");
        tariffLink.setVisible(false);
        tariffLink.managedProperty().bind(tariffLink.visibleProperty());
        tariffLink.setOnAction(event -> {
            if (trading != null) demo.ui.fx.trading.TariffView.open(getScene() == null ? null : getScene().getWindow(), trading.mode(),
                    trading.environment().clock(), this::updateEstimate);
        });
        getChildren().addAll(tradingMode, picker, quoteRow, new HBox(0, buy, sell), fields(), capabilityNote, estimate, available,
                tradingNote, tariffLink, actions, review, costPreview, status);
        watchInputs();
        applyOptions();
        updateEstimate();
    }

    @Override public javafx.beans.value.ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** The entry's venue is preselected; every other venue of the instrument stays selectable. */
    public void openEntry(WatchlistEntry entry) {
        picker.showListingWithAlternatives(entry.instrumentName(), entry.listing());
    }

    public void openInstrument(Instrument instrument) {
        picker.showInstrument(instrument);
    }

    /**
     * Follow a selection made elsewhere, e.g. in the chart. Its venue is only a preselection:
     * all venues of the instrument are offered and a change here stays local to the ticket.
     */
    public void showSelection(Instrument instrument, Listing listing) {
        if (instrument == null) {
            picker.clear();
            return;
        }
        if (listing != null) picker.showListingWithAlternatives(instrument, listing);
        else picker.showInstrument(instrument);
    }

    public void setLinked(boolean linked) {
        picker.setSearchVisible(!linked);
    }

    public void setOnListingChosen(java.util.function.Consumer<Listing> handler) {
        picker.setOnUserListingChange(handler);
    }

    /** See {@link InstrumentPicker#setListingPreference}. */
    public void setListingPreference(com.aresstack.aitrader.application.workspace.ListingPreference preference) {
        picker.setListingPreference(preference);
    }

    /** Fill the ticket from a command; null fields keep their current value. */
    public void applyDraft(OrderDraft.Side draftSide, OrderDraft.Type draftType, BigDecimal draftQuantity,
                           BigDecimal draftLimit, BigDecimal draftStop, LocalDate draftValidUntil) {
        if (draftSide == OrderDraft.Side.SELL) sell.setSelected(true);
        if (draftSide == OrderDraft.Side.BUY) buy.setSelected(true);
        if (draftType != null) {
            if (!type.getItems().contains(draftType)) status.setText(OrderReviewText.typeName(draftType)
                    + " wird an diesem Handelsplatz nicht angeboten.");
            else type.setValue(draftType);
        }
        if (draftQuantity != null) quantity.setText(plain(draftQuantity));
        if (draftLimit != null) limit.setText(plain(draftLimit));
        if (draftStop != null) stop.setText(plain(draftStop));
        if (draftValidUntil != null) {
            if (validity.getItems().contains(OrderDraft.Validity.GOOD_TILL_DATE)) {
                validity.setValue(OrderDraft.Validity.GOOD_TILL_DATE);
            }
            validUntil.setValue(draftValidUntil);
        }
    }

    /** Capabilities currently applied to the ticket, e.g. for tests and diagnostics. */
    public OrderCapabilities capabilities() {
        return capabilities;
    }

    /**
     * Let the ticket send its draft through the order desk. The button stays greyed out while the
     * desk is locked, which is the case for every real connection.
     */
    public void attachOrderDesk(OrderDesk desk) {
        orderDesk = desk;
        send.setDisable(desk == null || !desk.open());
        send.getTooltip().setText(desk == null || !desk.open()
                ? (desk == null ? "Orderaufgabe gesperrt" : desk.lockReason())
                : "Order nach Rückfrage verbindlich senden");
    }

    /** How the ticket asks before sending; tests answer without a dialog. */
    void setOrderAsker(OrderFlow.Asker asker) {
        orderAsker = asker;
    }

    private void send() {
        if (orderDesk == null || !orderDesk.open()) return;
        Optional<OrderDraft> draft = draft(true);
        if (draft.isEmpty()) return;
        ReviewOrderDraft.Review result = reviewer.review(draft.get(), lastQuote, List.copyOf(cash), LocalDate.now(), capabilities);
        String instrumentName = picker.instrument() == null ? draft.get().listing().instrumentId() : picker.instrument().name();
        String description = OrderReviewText.describe(result, instrumentName,
                side -> side == OrderDraft.Side.BUY ? "Kauf" : "Verkauf", OrderReviewText::typeName);
        if (result.rejected()) {
            // The venue's rules are only known here; a draft they reject is never offered for sending.
            review.setText(description);
            status.setText("Nicht gesendet: Die Prüfung lehnt die Order ab.");
            return;
        }
        status.setText("");
        new OrderFlow(orderDesk, orderAsker, worker, Platform::runLater, text -> { if (!closed) status.setText(text); })
                .place(draft.get(), lastQuote, List.copyOf(cash), description);
    }

    /** Add the LiveTrading quote request section below the order actions. */
    public void attachLiveTrading(com.aresstack.aitrader.application.livetrading.LiveTrading trading) {
        if (liveTrading != null || trading == null) return;
        liveTrading = new demo.ui.fx.livetrading.LiveTradingView(trading, this::quoteDraft,
                () -> picker.instrument() == null ? "" : picker.instrument().name(), worker);
        getChildren().add(getChildren().indexOf(status), liveTrading);
        liveTrading.listingChanged(picker.listing());
    }

    private void assignIds() {
        quantity.setId("order-quantity");
        status.setId("order-status");
        review.setId("order-review");
        limit.setId("order-limit");
        stop.setId("order-stop");
        type.setId("order-type");
        estimate.setId("order-estimate");
        bid.setId("order-bid");
        ask.setId("order-ask");
        buy.setId("order-buy");
        sell.setId("order-sell");
        trailing.setId("order-trailing");
        trailingUnit.setId("order-trailing-unit");
        validity.setId("order-validity");
        validUntil.setId("order-valid-until");
        restriction.setId("order-restriction");
        followUp.setId("order-follow-up");
        followUpType.setId("order-follow-up-type");
        followUpLimit.setId("order-follow-up-limit");
        followUpStop.setId("order-follow-up-stop");
        capabilityNote.setId("order-capabilities");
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
        type.setConverter(converter(OrderReviewText::typeName));
        type.valueProperty().addListener((observable, oldValue, value) -> updateFields());
    }

    private void configureExtendedFields() {
        trailingUnit.setConverter(converter(OrderReviewText::unitName));
        validity.setConverter(converter(OrderReviewText::validityName));
        restriction.setConverter(converter(OrderReviewText::restrictionName));
        followUpType.setConverter(converter(OrderReviewText::typeName));
        trailing.setPromptText("Abstand");
        followUpLimit.setPromptText("Limit");
        followUpStop.setPromptText("Stop");
        followUpSide.getStyleClass().add("caption");
        validity.valueProperty().addListener((observable, oldValue, value) -> updateFields());
        followUp.selectedProperty().addListener((observable, oldValue, value) -> updateFields());
        followUpType.valueProperty().addListener((observable, oldValue, value) -> updateFields());
        sides.selectedToggleProperty().addListener((observable, oldValue, value) -> updateFields());
    }

    /** Null renders as the broker default, e.g. for an unspecified validity. */
    private static <T> StringConverter<T> converter(java.util.function.Function<T, String> name) {
        return new StringConverter<>() {
            @Override public String toString(T value) { return name.apply(value); }
            @Override public T fromString(String value) { return null; }
        };
    }

    /** Offer exactly the forms the venue accepts and keep compatible selections. */
    private void applyOptions() {
        options = rules.options(capabilities);
        setItems(type, options.types(), OrderDraft.Type.MARKET);
        setItems(trailingUnit, options.trailingUnits(), TrailingOffset.Unit.PERCENT);
        List<OrderDraft.Validity> validities = new java.util.ArrayList<>();
        validities.add(null);
        validities.addAll(options.validities());
        setItems(validity, validities, null);
        setItems(restriction, options.restrictions(), OrderDraft.Restriction.NONE);
        setItems(followUpType, options.types().stream().filter(OrderDraft.Type::basic).toList(), OrderDraft.Type.LIMIT);
        if (!options.followUp()) followUp.setSelected(false);
        capabilityNote.setText(OrderReviewText.capabilities(options));
        updateFields();
    }

    /** Reapply earlier choices where the venue still offers them. */
    private void restore(FormSelection pending) {
        restore(type, pending.type());
        restore(validity, pending.validity());
        restore(restriction, pending.restriction());
        restore(trailingUnit, pending.trailingUnit());
        restore(followUpType, pending.followUpType());
        updateFields();
        if (pending.followUp() && followUp.isVisible()) followUp.setSelected(true);
    }

    private static <T> void restore(ComboBox<T> box, T value) {
        if (value != null && box.getItems().contains(value)) box.setValue(value);
    }

    private static <T> void setItems(ComboBox<T> box, List<T> items, T preferred) {
        T current = box.getValue();
        box.getItems().setAll(items);
        if (current != null && items.contains(current)) box.setValue(current);
        else if (items.contains(preferred)) box.setValue(preferred);
        else box.setValue(items.isEmpty() ? null : items.get(0));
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
            OrderDraft.Type selected = type.getValue();
            if ((selected == null || selected == OrderDraft.Type.MARKET || selected == OrderDraft.Type.TRAILING_STOP)
                    && type.getItems().contains(OrderDraft.Type.LIMIT)) type.setValue(OrderDraft.Type.LIMIT);
            selected = type.getValue();
            if (selected == OrderDraft.Type.STOP) stop.setText(plain(value.price()));
            else if (selected != null && selected.requiresLimit()) limit.setText(plain(value.price()));
        });
    }

    private GridPane fields() {
        fields.setHgap(8);
        // Margins instead of a vertical gap: GridPane keeps gaps for hidden rows.
        fields.setVgap(0);
        quantity.setPromptText("Stück");
        limit.setPromptText("Limit");
        stop.setPromptText("Stop");
        validUntil.setPromptText("Datum");
        HBox trailingRow = new HBox(6, trailing, trailingUnit);
        HBox followUpPrices = new HBox(6, followUpLimit, followUpStop);
        Node[][] rows = {
                {new Label("Menge"), quantity},
                {new Label("Ordertyp"), type},
                {new Label("Limit"), limit},
                {new Label("Stop"), stop},
                {new Label("Trailing-Abstand"), trailingRow},
                {new Label("Gültigkeit"), validity},
                {new Label("Gültig bis"), validUntil},
                {new Label("Ausführung"), restriction},
                {new Label(""), followUp},
                {new Label("Folgeorder"), new HBox(6, followUpType, followUpSide)},
                {new Label("Folge-Preis"), followUpPrices}};
        for (int row = 0; row < rows.length; row++) {
            fields.addRow(row, rows[row]);
            for (Node node : rows[row]) GridPane.setMargin(node, new Insets(3, 0, 3, 0));
            rowLabels.put(rows[row][1], rows[row][0]);
        }
        return fields;
    }

    private void showRow(Node field, boolean visible) {
        for (Node node : List.of(field, rowLabels.get(field))) {
            node.setVisible(visible);
            node.setManaged(visible);
        }
    }

    private Node row(Node child) {
        return child.getParent() instanceof HBox box && rowLabels.containsKey(box) ? box : child;
    }

    private void watchInputs() {
        quantity.textProperty().addListener((observable, oldValue, value) -> inputChanged());
        limit.textProperty().addListener((observable, oldValue, value) -> inputChanged());
        stop.textProperty().addListener((observable, oldValue, value) -> inputChanged());
        sides.selectedToggleProperty().addListener((observable, oldValue, value) -> inputChanged());
        type.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        validUntil.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        trailing.textProperty().addListener((observable, oldValue, value) -> inputChanged());
        trailingUnit.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        validity.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        restriction.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        followUp.selectedProperty().addListener((observable, oldValue, value) -> inputChanged());
        followUpType.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        followUpLimit.textProperty().addListener((observable, oldValue, value) -> inputChanged());
        followUpStop.textProperty().addListener((observable, oldValue, value) -> inputChanged());
    }

    private void inputChanged() {
        review.setVisible(false);
        costs.draftChanged();
        if (liveTrading != null) liveTrading.draftChanged();
        updateEstimate();
    }

    /**
     * Let the ticket show what the trading system knows about the draft: the environment (demo,
     * simulation or live), the fee by the tariff and, for a sale, the free pieces and the remainder.
     */
    public void attachTrading(com.aresstack.aitrader.application.trading.desk.TradingDesk desk) {
        trading = desk;
        tradingMode.getChildren().setAll(demo.ui.fx.trading.TradingUi.modeBadge(desk.mode()));
        tradingMode.setVisible(true);
        updateEstimate();
    }

    private void updateTradingNote(Optional<OrderDraft> draft, Optional<BigDecimal> value) {
        if (trading == null) return;
        String text = "";
        try {
            BigDecimal size = draft.map(OrderDraft::quantity).orElse(null);
            text = demo.ui.fx.trading.OrderTicketNote.describe(trading, picker.instrument(), picker.listing(), side(), type.getValue(),
                    size, value.orElse(null));
        } catch (RuntimeException ignored) {
            // The note is an addition; the ticket works without it.
        }
        tradingNote.setText(text);
        tradingNote.setVisible(!text.isBlank());
        tariffLink.setVisible(text.contains("Gebühr laut Tarif: " + demo.ui.fx.trading.TradingText.UNKNOWN));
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

    /** Show conditional fields only when the selected form needs them. */
    private void updateFields() {
        if (fields.getChildren().isEmpty()) return;
        OrderDraft.Type selected = type.getValue();
        boolean hasType = selected != null;
        showRow(limit, hasType && selected.requiresLimit());
        showRow(stop, hasType && selected.requiresStop());
        showRow(row(trailing), hasType && selected.requiresTrailingOffset());
        showRow(validity, validity.getItems().size() > 1);
        showRow(validUntil, validity.getValue() == OrderDraft.Validity.GOOD_TILL_DATE);
        showRow(restriction, restriction.getItems().size() > 1
                && (selected == OrderDraft.Type.MARKET || selected == OrderDraft.Type.LIMIT));
        boolean followUpOffered = options.followUp() && hasType && selected.basic();
        if (!followUpOffered) followUp.setSelected(false);
        showRow(followUp, followUpOffered);
        boolean followUpShown = followUp.isSelected();
        showRow(row(followUpType), followUpShown);
        OrderDraft.Type next = followUpType.getValue();
        followUpSide.setText(side() == OrderDraft.Side.BUY ? "Verkauf, gleiche Menge" : "Kauf, gleiche Menge");
        followUpLimit.setVisible(next != null && next.requiresLimit());
        followUpLimit.setManaged(followUpLimit.isVisible());
        followUpStop.setVisible(next != null && next.requiresStop());
        followUpStop.setManaged(followUpStop.isVisible());
        showRow(row(followUpLimit), followUpShown && (followUpLimit.isVisible() || followUpStop.isVisible()));
    }

    private void connectionChanged(ConnectionController.State state) {
        demo.ui.fx.connection.StaleData.mark(quote, state == ConnectionController.State.RECONNECTING);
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
        if (liveTrading != null) liveTrading.listingChanged(listing);
        retireQuote();
        long version = ++quoteVersion;
        showQuote(null);
        Instrument instrument = picker.instrument();
        title.set(instrument == null ? "Order" : "Order – " + instrument.name());
        // Remember the form before the temporary unknown state, so a reload (e.g. after a
        // reconnect) restores what the returned capabilities still allow.
        FormSelection pending = new FormSelection(type.getValue(), validity.getValue(), restriction.getValue(),
                trailingUnit.getValue(), followUp.isSelected(), followUpType.getValue());
        capabilities = OrderCapabilities.unknown(listing == null ? "Handelsplatz auswählen."
                : "Ordermöglichkeiten werden geladen …");
        applyOptions();
        if (listing == null) return;
        worker.submit(() -> loadCapabilities(version, listing, pending));
        worker.submit(() -> subscribeQuote(version, listing));
    }

    /** Read-only lookup; a failure leaves the capabilities unknown instead of guessing. */
    private record FormSelection(OrderDraft.Type type, OrderDraft.Validity validity, OrderDraft.Restriction restriction,
                                 TrailingOffset.Unit trailingUnit, boolean followUp, OrderDraft.Type followUpType) {
    }

    private void loadCapabilities(long version, Listing listing, FormSelection pending) {
        OrderCapabilities loaded;
        try {
            loaded = capabilitiesPort.capabilities(listing);
            if (loaded == null) loaded = OrderCapabilities.unknown("Keine Angaben zu Ordermöglichkeiten.");
        } catch (RuntimeException failure) {
            loaded = OrderCapabilities.unknown("Ordermöglichkeiten nicht abrufbar: " + InstrumentText.failure(failure));
        }
        OrderCapabilities result = loaded;
        Platform.runLater(() -> {
            if (closed || quoteVersion != version) return;
            capabilities = result;
            applyOptions();
            restore(pending);
            inputChanged();
        });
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
            updateTradingNote(draft, Optional.empty());
            return;
        }
        ReviewOrderDraft.Review result = reviewer.review(draft.get(), lastQuote, List.copyOf(cash), LocalDate.now());
        updateTradingNote(draft, result.estimatedValue());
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
        ReviewOrderDraft.Review result = reviewer.review(draft.get(), lastQuote, List.copyOf(cash), LocalDate.now(),
                capabilities);
        String instrumentName = picker.instrument() == null
                ? draft.get().listing().instrumentId() : picker.instrument().name();
        review.setText(OrderReviewText.describe(result, instrumentName,
                side -> side == OrderDraft.Side.BUY ? "Kauf" : "Verkauf", OrderReviewText::typeName));
        review.setVisible(true);
        status.setText("");
    }

    /** Listing, side and quantity for a quote request; limit, stop and validity do not apply. */
    private Optional<OrderDraft> quoteDraft() {
        try {
            if (picker.listing() == null) throw new IllegalArgumentException("Handelsplatz auswählen.");
            return Optional.of(new OrderDraft(picker.listing(), side(), OrderDraft.Type.MARKET,
                    decimal(quantity, "Menge"), null, null, null));
        } catch (IllegalArgumentException failure) {
            status.setText(OrderReviewText.inputError(failure));
            return Optional.empty();
        }
    }

    private Optional<OrderDraft> draft(boolean report) {
        try {
            if (picker.listing() == null) throw new IllegalArgumentException("Handelsplatz auswählen.");
            OrderDraft.Type selected = type.getValue();
            if (selected == null) throw new IllegalArgumentException("Kein Ordertyp an diesem Handelsplatz verfügbar.");
            BigDecimal size = decimal(quantity, "Menge");
            OrderDraft.Builder builder = OrderDraft.builder(picker.listing(), side(), selected, size)
                    .limit(selected.requiresLimit() ? decimal(limit, "Limit") : null)
                    .stop(selected.requiresStop() ? decimal(stop, "Stop") : null)
                    .validity(validity.getValue())
                    .validUntil(validity.getValue() == OrderDraft.Validity.GOOD_TILL_DATE ? validUntil.getValue() : null)
                    .restriction(restriction.isVisible() ? restriction.getValue() : OrderDraft.Restriction.NONE);
            if (selected.requiresTrailingOffset()) {
                BigDecimal distance = decimal(trailing, "Trailing-Abstand");
                if (distance == null) throw new IllegalArgumentException("Trailing offset is required.");
                if (trailingUnit.getValue() == null) throw new IllegalArgumentException("Trailing-Einheit wählen.");
                builder.trailingOffset(new TrailingOffset(distance, trailingUnit.getValue()));
            }
            if (followUp.isSelected()) builder.followUp(followUpDraft(size));
            return Optional.of(builder.build());
        } catch (IllegalArgumentException failure) {
            if (report) status.setText(OrderReviewText.inputError(failure));
            return Optional.empty();
        }
    }

    /** Follow-up on the same listing in the opposite direction with the same quantity. */
    private OrderDraft followUpDraft(BigDecimal size) {
        OrderDraft.Type next = followUpType.getValue();
        if (next == null) throw new IllegalArgumentException("Ordertyp der Folgeorder wählen.");
        OrderDraft.Side opposite = side() == OrderDraft.Side.BUY ? OrderDraft.Side.SELL : OrderDraft.Side.BUY;
        return OrderDraft.builder(picker.listing(), opposite, next, size)
                .limit(next.requiresLimit() ? decimal(followUpLimit, "Folge-Limit") : null)
                .stop(next.requiresStop() ? decimal(followUpStop, "Folge-Stop") : null)
                .build();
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
        if (liveTrading != null) liveTrading.close();
        picker.close();
        worker.shutdown();
    }
}
