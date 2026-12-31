package demo.ui.fx;

import com.aresstack.aitrader.application.EstimateOrderCosts;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.OrderFormRules;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.PracticeOrderForms;
import com.aresstack.aitrader.application.ReviewOrderDraft;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.application.trading.cost.CheaperOrder;
import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.practice.IndexOffer;
import demo.ui.fx.practice.Numbers;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeDialogs;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.practice.ShareOffer;
import demo.ui.fx.practice.TicketPractice;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.product.UnderlyingPrices;
import demo.ui.fx.trading.BankOutlook;
import demo.ui.fx.trading.OutlookText;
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
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;

/**
 * Order ticket for preparing and locally reviewing an order draft.
 *
 * <p>Order placement stays disabled. The "Kosten" button only asks the read-only
 * {@link OrderCostPort} for a non-binding preview; any input change discards that preview. The offered order types, validities,
 * restrictions and follow-up orders follow the selected venue's {@link OrderCapabilities};
 * conditional fields are only shown when the chosen form needs them.
 */
public final class OrderPreparationView extends VBox implements AutoCloseable, TitledView {
    private static final DateTimeFormatter QUOTE_DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");
    private static final DateTimeFormatter QUOTE_TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** How long an order begun for one instrument waits while the ticket shows others; later its prices are of yesterday. */
    private static final Duration BEGUN_KEPT = Duration.ofMinutes(30);
    /** From this width on both prices fit beside each other with the pieces they are for. */
    private static final double ROOM_FOR_SIZES = 350;
    private static final String BUY_STYLE = "-fx-base: #2e7d32; -fx-font-weight: bold;";
    private static final String SELL_STYLE = "-fx-base: #c62828; -fx-font-weight: bold;";

    private final MarketOverview overview;
    private final ConnectionController connection;
    private final ObservableList<AccountCash> cash;
    private CurrencyRates rates = CurrencyRates.none();
    private ReviewOrderDraft reviewer = new ReviewOrderDraft();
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
    private OrderFlow.Asker orderAsker = new FxOrderAsker(this::window);
    /** Everything an order needs; gone for an index, which cannot be bought. */
    private final VBox form = new VBox(8);
    private final FlowPane quoteButtons = new FlowPane(6, 4, bid, ask);
    private IndexOffer indexOffer;
    private ShareOffer shareOffer;
    private final Button previewButton = new Button("Prüfen");
    private final Button costButton = new Button("Kosten");
    private final HBox actions = new HBox(6, previewButton, costButton, send);
    private SendBar sendBar;
    /** The depot the order is for, on top of the ticket; empty where the ticket stands alone. */
    private final HBox accountRow = new HBox(6);
    private final HBox quantityRow = new HBox(6, quantity);
    private final HBox limitRow = new HBox(6, limit);
    private final HBox stopRow = new HBox(6, stop);
    /** Below target and stop of a product: where the share behind it stands then. */
    private final HBox followUpUnderlying = new HBox(6);
    private demo.ui.fx.account.AccountOverviewController accounts;
    private demo.ui.fx.account.AccountChooser accountChooser;
    private TicketPractice practice;
    private demo.ui.fx.research.events.DatesAhead dates;
    /** Prices of the share behind a product; null until attached. */
    private UnderlyingPrices underlying;
    private static final PracticeOrderForms PRACTICE_FORMS = new PracticeOrderForms();
    private final ChangeListener<com.aresstack.aitrader.domain.AccountId> accountListener = (observable, before, now) -> accountChanged();
    /** What a sale brings depends on what the depot says its pieces have cost. */
    private final ChangeListener<com.aresstack.aitrader.domain.AccountPortfolio> holdingsListener = (observable, before, now) -> updateEstimate();
    /** Where a prefilled order came from. */
    private String origin = "";
    /** The instrument the entries are for, and its venue; a number of pieces or a price says nothing about another one. */
    private Instrument enteredFor;
    private Listing enteredAt;
    /** Orders begun for other instruments, the last one at the end: a look at another chart costs nobody what was entered. */
    private final java.util.Map<String, Begun> begun = new java.util.LinkedHashMap<>();
    /** The way back to the last of them. */
    private final javafx.scene.control.Hyperlink unfinished = new javafx.scene.control.Hyperlink();
    private java.util.function.BiConsumer<Instrument, Listing> onReturn = this::showSelection;
    /** The numbers still standing in the ticket belong to an order that went out. */
    private boolean gone;
    /** What the message says about the entries as they were; the next change of them makes it old. */
    private String remark = "";
    /** Whether an order is on its way, from the click to what became of it. */
    private boolean sending;
    private Consumer<OrderSubmission> onSent = result -> { };
    private final Label tradingNote = new Label();
    private final HBox tradingMode = new HBox();
    /** What comes of an order of the bank in the end; the practice account says it itself. */
    private final Label outlook = new Label();
    /** To the fees of the bank, where the program does not know what this order costs. */
    private final javafx.scene.control.Hyperlink feesLink = new javafx.scene.control.Hyperlink("Gebühren deiner Bank");
    private Consumer<Runnable> feesPage;
    /** Below the pieces: a few more of them would save the fee. */
    private final demo.ui.fx.trading.CheaperOrderLink cheaper = new demo.ui.fx.trading.CheaperOrderLink(this::cheaper, pieces -> quantity.setText(plain(pieces)));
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
        picker.stacked("Wertpapier", "Handelsplatz");
        picker.setOnStatus(status::setText);
        picker.setOnListingSelected(this::selectListing);
        setPadding(new Insets(10));
        setSpacing(8);
        configureSide();
        configureType();
        configureExtendedFields();
        configureQuoteButtons();
        assignIds();
        previewButton.setTooltip(new Tooltip("Entwurf lokal prüfen; es wird nichts übermittelt"));
        previewButton.setId("order-preview");
        previewButton.setDefaultButton(true);
        previewButton.setOnAction(event -> preview());
        previewButton.managedProperty().bind(previewButton.visibleProperty());
        send.setId("order-send");
        send.setDisable(true);
        send.setTooltip(new Tooltip("Orderaufgabe gesperrt"));
        send.setOnAction(event -> send());
        costButton.managedProperty().bind(costButton.visibleProperty());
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
        // One below the other where both prices do not fit beside each other.
        quoteButtons.setAlignment(Pos.CENTER_LEFT);
        quoteButtons.managedProperty().bind(quoteButtons.visibleProperty());
        quote.getStyleClass().add("caption");
        VBox quoteRow = new VBox(4, quoteButtons, quote);
        accountRow.setAlignment(Pos.CENTER_LEFT);
        accountRow.setVisible(false);
        accountRow.managedProperty().bind(accountRow.visibleProperty());
        quantityRow.setAlignment(Pos.CENTER_LEFT);
        for (Label label : new Label[] {capabilityNote, estimate, available, quote, outlook}) {
            label.managedProperty().bind(label.visibleProperty().and(label.textProperty().isNotEmpty()));
        }
        tradingNote.setId("order-trading-note");
        tradingNote.setWrapText(true);
        tradingNote.getStyleClass().add("caption");
        tradingNote.setVisible(false);
        tradingNote.managedProperty().bind(tradingNote.visibleProperty());
        tradingMode.setAlignment(Pos.CENTER_RIGHT);
        tradingMode.managedProperty().bind(tradingMode.visibleProperty());
        tradingMode.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        tradingMode.setVisible(false);
        feesLink.setId("order-fees-open");
        // It begins where the lines above it do.
        feesLink.setPadding(Insets.EMPTY);
        feesLink.setVisible(false);
        feesLink.managedProperty().bind(feesLink.visibleProperty());
        feesLink.setOnAction(event -> feesPage.accept(this::updateEstimate));
        unfinished.setId("order-unfinished");
        unfinished.setMaxWidth(Double.MAX_VALUE);
        unfinished.setVisible(false);
        unfinished.managedProperty().bind(unfinished.visibleProperty());
        unfinished.setOnAction(event -> lastBegun().ifPresent(order -> onReturn.accept(order.instrument(), order.listing())));
        form.getChildren().addAll(new HBox(0, buy, sell), fields(), capabilityNote, estimate, available, tradingNote, outlook, feesLink,
                actions, review, costPreview);
        form.managedProperty().bind(form.visibleProperty());
        getChildren().addAll(tradingMode, accountRow, picker, unfinished, quoteRow, form, status);
        widthProperty().addListener((observable, before, width) -> Platform.runLater(this::showPrices));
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
        // An order begun here goes on at its venue.
        Begun order = begun.get(instrument.id());
        Listing venue = order == null || order.listing() == null ? listing : order.listing();
        if (venue != null) picker.showListingWithAlternatives(instrument, venue);
        else picker.showInstrument(instrument);
    }

    /** Whether the ticket is about this instrument already, at whichever venue. */
    public boolean shows(Instrument instrument) {
        return picker.instrument() != null && instrument != null && picker.instrument().id().equals(instrument.id());
    }

    /** Whether the ticket is at this venue already; no particular venue is any. */
    public boolean shows(Listing listing) {
        return listing == null || picker.listing() != null && picker.listing().id().equals(listing.id());
    }

    /** The order button for a window lower than the ticket; belongs over the lower edge of {@code scroll}. */
    public Node sendBar(javafx.scene.control.ScrollPane scroll) {
        javafx.beans.value.ObservableValue<String> total = practice == null ? new javafx.beans.property.SimpleStringProperty("") : practice.totalProperty();
        javafx.beans.value.ObservableValue<String> problem = practice == null ? new javafx.beans.property.SimpleStringProperty("") : practice.problemProperty();
        sendBar = new SendBar(scroll, actions, () -> send.isDisable() && previewButton.isVisible() ? previewButton : send, total,
                javafx.beans.binding.Bindings.createStringBinding(() -> status.getText().isBlank() ? problem.getValue() : status.getText(), status.textProperty(), problem));
        for (Label answer : List.of(review, costPreview)) {
            answer.visibleProperty().addListener((observable, before, shown) -> { if (shown) sendBar.reveal(answer); });
        }
        return sendBar;
    }

    public void setLinked(boolean linked) {
        picker.setSearchVisible(!linked);
    }

    /** How the user gets back to an instrument with an unfinished order; without a handler only the ticket turns to it. */
    public void setOnReturn(java.util.function.BiConsumer<Instrument, Listing> handler) {
        onReturn = handler;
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
        if (picker.instrument() != null) turnTo(picker.instrument());
        if (draftSide == OrderDraft.Side.SELL) sell.setSelected(true);
        if (draftSide == OrderDraft.Side.BUY) buy.setSelected(true);
        if (draftType != null) {
            if (!type.getItems().contains(draftType)) status.setText(OrderReviewText.typeName(draftType)
                    + " wird an diesem Handelsplatz nicht angeboten.");
            else type.setValue(draftType);
        }
        if (draftQuantity != null) quantity.setText(plain(draftQuantity));
        if (draftLimit != null) limit.setText(Numbers.price(draftLimit));
        if (draftStop != null) stop.setText(Numbers.price(draftStop));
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
     * desk is locked, which is the case for every depot of a real connection.
     */
    public void attachOrderDesk(OrderDesk desk) {
        orderDesk = desk;
        showDesk();
    }

    /** Whether and how the chosen depot takes orders. */
    private void showDesk() {
        boolean open = orderDesk != null && orderDesk.open();
        boolean practising = practising();
        send.setDisable(!open);
        send.setText(practising ? "Übungsorder senden" : "Senden");
        send.getTooltip().setText(orderDesk == null ? "Orderaufgabe gesperrt" : !open ? orderDesk.lockReason()
                : practising ? "Mit Spielgeld gegen echte Kurse" : "Order nach Rückfrage verbindlich senden");
        // The practice account shows value and fee while typing, and its overview comes with the sending.
        previewButton.setVisible(!practising);
        costButton.setVisible(!practising);
        estimate.setVisible(!practising);
        available.setVisible(!practising);
        outlook.setVisible(!practising);
        showCapabilities();
        tradingMode.setVisible(trading != null && !practising);
        if (sendBar != null) sendBar.place();
        if (liveTrading != null) {
            liveTrading.setVisible(!practising);
            liveTrading.setManaged(!practising);
        }
    }

    /** Which order forms there are says the choice itself; a sentence is only needed where there is none. */
    private void showCapabilities() {
        capabilityNote.setVisible(!practising() && options.types().isEmpty());
    }

    /** Show which depot the order is for, and let the user change it. */
    public void attachAccounts(demo.ui.fx.account.AccountOverviewController overview) {
        if (accounts != null || overview == null) return;
        accounts = overview;
        accountChooser = new demo.ui.fx.account.AccountChooser(overview, "order-account");
        accountChooser.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(accountChooser, javafx.scene.layout.Priority.ALWAYS);
        getChildren().remove(tradingMode);
        accountRow.getChildren().setAll(accountChooser, tradingMode);
        accountRow.setVisible(true);
        overview.selectedProperty().addListener(accountListener);
        overview.portfolioProperty().addListener(holdingsListener);
        accountChanged();
    }

    /** Take orders for the practice accounts as well; needs {@link #attachAccounts} before. */
    public void attachPractice(PracticeDesk desk) {
        if (practice != null || desk == null || accounts == null) return;
        practice = new TicketPractice(desk, accounts, new TicketPractice.Entries() {
            @Override public Instrument instrument() { return picker.instrument(); }
            @Override public Listing listing() { return picker.listing(); }
            @Override public OrderDraft.Side side() { return OrderPreparationView.this.side(); }
            @Override public Optional<OrderDraft> draft() { return OrderPreparationView.this.draft(false); }
            @Override public OrderDraft piece() { return OrderPreparationView.this.piece(); }
            @Override public PracticeExit exit() { return OrderPreparationView.this.exit(); }
            @Override public PracticeExit wished() { return OrderPreparationView.this.wished(); }
            @Override public void enterQuantity(BigDecimal pieces) { quantity.setText(plain(pieces)); }
            @Override public void report(String text) { remark(text); }
        }, new PracticeDialogs(desk, accounts, this::window));
        accountRow.getChildren().addAll(practice.badge(), practice.options());
        quantityRow.getChildren().add(practice.share());
        form.getChildren().addAll(form.getChildren().indexOf(available) + 1, practice.notes());
        accountChanged();
    }

    /** Warn of what lies ahead for a security before it is bought, such as its quarterly report. */
    public void attachDates(demo.ui.fx.research.events.DatesAhead strip) {
        if (dates != null || strip == null) return;
        dates = strip;
        form.getChildren().add(form.getChildren().indexOf(feesLink) + 1, strip);
        sides.selectedToggleProperty().addListener((observable, before, now) -> showDates());
        showDates();
    }

    /** Beside every price of a product the price of the share behind it; either of them may be typed. */
    public void attachUnderlying(UnderlyingPrices prices) {
        if (underlying != null || prices == null) return;
        underlying = prices;
        limitRow.getChildren().add(prices.beside(limit, () -> side() == OrderDraft.Side.BUY));
        stopRow.getChildren().add(prices.beside(stop, () -> side() == OrderDraft.Side.BUY));
        for (TextField price : List.of(followUpLimit, followUpStop)) {
            // What follows goes the other way round: a purchase is sold again.
            TextField level = prices.field(price, () -> side() == OrderDraft.Side.SELL);
            level.visibleProperty().bind(price.visibleProperty());
            level.managedProperty().bind(price.managedProperty());
            HBox.setHgrow(level, Priority.ALWAYS);
            followUpUnderlying.getChildren().add(level);
        }
        ((Label) rowLabels.get(followUpUnderlying)).textProperty().bind(prices.nameProperty().concat(" bei"));
        prices.presentProperty().addListener((observable, before, now) -> updateFields());
        sides.selectedToggleProperty().addListener((observable, before, now) -> prices.refresh());
        prices.until(lastDay());
        prices.show(picker.instrument());
        updateFields();
    }

    /**
     * The ways to products on the security shown.
     *
     * @param index takes the place of the form for an index
     * @param share stands beside the name of a share
     */
    public void attachOffers(IndexOffer index, ShareOffer share) {
        if (indexOffer != null) return;
        indexOffer = index;
        shareOffer = share;
        share.setWished(this::wished);
        picker.beside(share);
        getChildren().add(getChildren().indexOf(form), index);
        showForm();
    }

    /** Where the purchase is to be sold again, as far as it is entered. */
    private PracticeExit wished() {
        boolean entered = followUp.isSelected() && side() == OrderDraft.Side.BUY;
        // The limit behind a stop is no target.
        boolean target = entered && followUpLimit.isVisible() && followUpType.getValue() != OrderDraft.Type.STOP_LIMIT;
        return new PracticeExit(entered && followUpStop.isVisible() ? Numbers.positive(followUpStop.getText()).orElse(null) : null,
                target ? Numbers.positive(followUpLimit.getText()).orElse(null) : null);
    }

    private void showForm() {
        if (indexOffer == null) return;
        boolean index = picker.instrument() != null && picker.instrument().isIndex();
        form.setVisible(!index);
        quoteButtons.setVisible(!index);
        indexOffer.show(index ? picker.instrument() : null, picker.listing());
        shareOffer.show(picker.instrument(), picker.listing());
        if (sendBar != null) sendBar.place();
    }

    private void showDates() {
        if (dates != null) dates.show(side() == OrderDraft.Side.BUY ? picker.instrument() : null);
    }

    /** Called after an order was accepted. */
    public void setOnSent(Consumer<OrderSubmission> handler) {
        onSent = handler == null ? result -> { } : handler;
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private boolean practising() {
        return practice != null && practice.practising();
    }

    /** Another depot: other order forms, other costs, another desk. */
    private void accountChanged() {
        review.setVisible(false);
        status.setText("");
        costs.draftChanged();
        showDesk();
        showForm();
        if (picker.listing() != null) selectListing(picker.listing());
        else if (practising()) offer(PRACTICE_FORMS.capabilities(null), form());
        else offer(OrderCapabilities.unknown("Handelsplatz auswählen."), form());
        updateEstimate();
    }

    /** Fill the ticket with an order for the practice account, for the user to look at and send. The ticket shows its security first. */
    public void prepare(PracticeTicket ticket) {
        if (!practising()) return;
        if (!shows(ticket.instrument()) || !shows(ticket.listing())) picker.showListingWithAlternatives(ticket.instrument(), ticket.listing());
        turnTo(picker.instrument());
        comesFrom(ticket.origin());
        boolean sale = ticket.side() == OrderDraft.Side.SELL;
        (sale ? sell : buy).setSelected(true);
        // A sale has its stop itself; for a purchase it says where the pieces are sold again.
        boolean stopped = sale && ticket.stop() != null, waits = !sale && ticket.from() != null;
        type.setValue(waits ? OrderDraft.Type.STOP : ticket.limit() == null ? stopped ? OrderDraft.Type.STOP : OrderDraft.Type.MARKET
                : stopped ? OrderDraft.Type.OCO : OrderDraft.Type.LIMIT);
        validity.setValue(ticket.until() != null ? OrderDraft.Validity.GOOD_TILL_DATE : stopped ? OrderDraft.Validity.GOOD_TILL_CANCELLED : OrderDraft.Validity.GOOD_FOR_DAY);
        validUntil.setValue(ticket.until());
        quantity.setText(ticket.quantity() == null ? "" : plain(ticket.quantity()));
        limit.setText(waits ? "" : Numbers.price(ticket.limit()));
        stop.setText(waits ? Numbers.price(ticket.from()) : stopped ? Numbers.price(ticket.stop()) : "");
        restriction.setValue(OrderDraft.Restriction.NONE);
        boolean exit = !sale && (ticket.stop() != null || ticket.target() != null);
        followUp.setSelected(exit);
        if (exit) {
            followUpType.setValue(ticket.stop() == null ? OrderDraft.Type.LIMIT : ticket.target() == null ? OrderDraft.Type.STOP : OrderDraft.Type.OCO);
            followUpLimit.setText(Numbers.price(ticket.target()));
            followUpStop.setText(Numbers.price(ticket.stop()));
        }
        status.setText("");
        quantity.requestFocus();
    }

    /** How the ticket asks before sending; tests answer without a dialog. */
    void setOrderAsker(OrderFlow.Asker asker) {
        orderAsker = asker;
    }

    private void send() {
        // The second click of a double click is not a second order.
        if (sending || orderDesk == null || !orderDesk.open()) return;
        Optional<OrderDraft> draft = draft(true);
        if (draft.isEmpty()) return;
        String instrumentName = picker.instrument() == null ? draft.get().listing().instrumentId() : picker.instrument().name();
        if (practising()) {
            status.setText("");
            sending = true;
            flow().practise(draft.get(), exit(), origin, instrumentName);
            return;
        }
        ReviewOrderDraft.Review result = reviewer.review(draft.get(), lastQuote, List.copyOf(cash), LocalDate.now(), capabilities);
        String description = described(result, instrumentName);
        if (result.rejected()) {
            // The venue's rules are only known here; a draft they reject is never offered for sending.
            review.setText(description);
            remark("Nicht gesendet: Die Prüfung lehnt die Order ab.");
            return;
        }
        status.setText("");
        sending = true;
        flow().place(draft.get(), lastQuote, List.copyOf(cash), description);
    }

    private OrderFlow flow() {
        Instrument sent = picker.instrument();
        return new OrderFlow(orderDesk, orderAsker, worker, Platform::runLater, this::answered)
                .onAccepted(result -> {
                    if (closed) return;
                    if (shows(sent)) wentOut();
                    else {
                        // The user has turned to another security meanwhile; nothing of this order is left to finish.
                        begun.remove(sent.id());
                        showUnfinished();
                    }
                    onSent.accept(result);
                });
    }

    /** The entries of an order that went out are not the next order's. */
    private void wentOut() {
        if (practising()) {
            String answer = status.getText();
            quantity.clear();
            followUp.setSelected(false);
            comesFrom("");
            remark(answer);
        }
        gone = true;
    }

    /** What became of an order, also when it was given up. An answer of the bank stays until the next step, whatever is entered meanwhile. */
    private void answered(String text) {
        sending = false;
        if (closed) return;
        if (practising()) remark(text);
        else status.setText(text);
    }

    /** Says something about the entries as they are now; it goes when they change. */
    private void remark(String text) {
        status.setText(text);
        remark = text;
    }

    /** Add the LiveTrading quote request section below the order actions. */
    public void attachLiveTrading(com.aresstack.aitrader.application.livetrading.LiveTrading trading) {
        if (liveTrading != null || trading == null) return;
        liveTrading = new demo.ui.fx.livetrading.LiveTradingView(trading, this::quoteDraft,
                () -> picker.instrument() == null ? "" : picker.instrument().name(), worker);
        form.getChildren().add(liveTrading);
        liveTrading.listingChanged(picker.listing());
        showDesk();
    }

    private void assignIds() {
        quantity.setId("order-quantity");
        status.setId("order-status");
        review.setId("order-review");
        limit.setId("order-limit");
        stop.setId("order-stop");
        type.setId("order-type");
        estimate.setId("order-estimate");
        estimate.setWrapText(true);
        available.setWrapText(true);
        outlook.setId("order-outlook");
        outlook.setWrapText(true);
        outlook.setTooltip(new Tooltip());
        bid.setId("order-bid");
        ask.setId("order-ask");
        buy.setId("order-buy");
        sell.setId("order-sell");
        trailing.setId("order-trailing");
        trailingUnit.setId("order-trailing-unit");
        validity.setId("order-validity");
        cheaper.setId("order-cheaper");
        validUntil.setId("order-valid-until");
        restriction.setId("order-restriction");
        followUp.setId("order-follow-up");
        followUpType.setId("order-follow-up-type");
        followUpLimit.setId("order-follow-up-limit");
        followUpStop.setId("order-follow-up-stop");
        capabilityNote.setId("order-capabilities");
    }

    private void configureSide() {
        AdvisorMay.name(sides, "Kauf oder Verkauf");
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
        followUpType.setConverter(converter(value -> practising() ? OrderReviewText.exitName(value, side()) : OrderReviewText.typeName(value)));
        trailing.setPromptText("Abstand");
        followUpLimit.setPromptText("Limit");
        followUpStop.setPromptText("Stopp");
        followUpSide.getStyleClass().add("caption");
        validity.valueProperty().addListener((observable, oldValue, value) -> updateFields());
        followUp.selectedProperty().addListener((observable, oldValue, value) -> updateFields());
        followUpType.valueProperty().addListener((observable, oldValue, value) -> updateFields());
        sides.selectedToggleProperty().addListener((observable, oldValue, value) -> {
            if (practising()) offerFollowUps();
            updateFields();
        });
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
        // Only the bank has a default of its own; a practice order says how long it is valid.
        if (!practising()) validities.add(null);
        validities.addAll(options.validities());
        setItems(validity, validities, practising() ? OrderDraft.Validity.GOOD_FOR_DAY : null);
        setItems(restriction, options.restrictions(), OrderDraft.Restriction.NONE);
        offerFollowUps();
        if (!options.followUp()) followUp.setSelected(false);
        capabilityNote.setText(OrderReviewText.capabilities(options));
        type.setTooltip(new Tooltip(options.source() == OrderCapabilities.Source.UNKNOWN
                ? "Welche Ordertypen dieser Handelsplatz annimmt, ist nicht bekannt. Hier stehen die üblichen." : capabilityNote.getText()));
        showCapabilities();
        updateFields();
    }

    /** What may follow the order: in practice a purchase is sold again at a target, at a stop, or at whichever comes first. */
    private void offerFollowUps() {
        // What nobody has chosen gives way to what this depot usually begins with.
        if (!followUp.isSelected()) followUpType.setValue(null);
        if (!practising()) {
            setItems(followUpType, options.types().stream().filter(OrderDraft.Type::basic).toList(), OrderDraft.Type.LIMIT);
        } else if (side() == OrderDraft.Side.BUY) {
            setItems(followUpType, List.of(OrderDraft.Type.OCO, OrderDraft.Type.LIMIT, OrderDraft.Type.STOP, OrderDraft.Type.STOP_LIMIT), OrderDraft.Type.OCO);
        } else {
            setItems(followUpType, List.of(OrderDraft.Type.LIMIT, OrderDraft.Type.STOP, OrderDraft.Type.STOP_LIMIT), OrderDraft.Type.LIMIT);
        }
    }

    /** Reapply earlier choices where the venue still offers them. */
    private void restore(FormSelection pending) {
        restore(type, pending.type());
        restore(validity, pending.validity());
        restore(restriction, pending.restriction());
        restore(trailingUnit, pending.trailingUnit());
        updateFields();
        if (!pending.followUp() || !followUp.isVisible()) return;
        restore(followUpType, pending.followUpType());
        followUp.setSelected(true);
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
            if (selected == OrderDraft.Type.STOP) stop.setText(Numbers.price(value.price()));
            else if (selected != null && selected.requiresLimit()) limit.setText(Numbers.price(value.price()));
        });
    }

    private GridPane fields() {
        fields.setHgap(8);
        // Margins instead of a vertical gap: GridPane keeps gaps for hidden rows.
        fields.setVgap(0);
        quantity.setPromptText("Stück");
        limit.setPromptText("Limit");
        stop.setPromptText("Stopp");
        validUntil.setPromptText("Datum");
        for (TextField price : List.of(limit, stop)) {
            // They fill their row; beside a product's price stands that of the share, and both have to be read.
            price.setPrefColumnCount(5);
            HBox.setHgrow(price, Priority.ALWAYS);
        }
        HBox trailingRow = new HBox(6, trailing, trailingUnit);
        HBox followUpPrices = new HBox(6, followUpLimit, followUpStop);
        Node[][] rows = {
                {new Label("Menge"), quantityRow},
                {new Label(), cheaper},
                {new Label("Ordertyp"), type},
                {new Label("Limit"), limitRow},
                {new Label("Stopp"), stopRow},
                {new Label("Trailing-Abstand"), trailingRow},
                {new Label("Gültigkeit"), validity},
                {new Label("Gültig bis"), validUntil},
                {new Label("Ausführung"), restriction},
                {new Label(""), followUp},
                {new Label("Folgeorder"), new HBox(6, followUpType, followUpSide)},
                {new Label("Folge-Preis"), followUpPrices},
                {new Label(), followUpUnderlying}};
        followUp.setWrapText(true);
        for (int row = 0; row < rows.length; row++) {
            fields.addRow(row, rows[row]);
            ((Label) rows[row][0]).setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            for (Node node : rows[row]) GridPane.setMargin(node, new Insets(3, 0, 3, 0));
            rowLabels.put(rows[row][1], rows[row][0]);
        }
        rowLabels.get(cheaper).managedProperty().bind(cheaper.visibleProperty());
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
        for (TextField number : numbers()) {
            number.textProperty().addListener((observable, oldValue, value) -> {
                gone = false;
                inputChanged();
            });
        }
        sides.selectedToggleProperty().addListener((observable, oldValue, value) -> inputChanged());
        type.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        validUntil.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        trailingUnit.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        validity.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        restriction.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
        followUp.selectedProperty().addListener((observable, oldValue, value) -> inputChanged());
        followUpType.valueProperty().addListener((observable, oldValue, value) -> inputChanged());
    }

    private void inputChanged() {
        if (remark.equals(status.getText())) status.setText("");
        remark = "";
        review.setVisible(false);
        costs.draftChanged();
        cheaper.typed();
        if (liveTrading != null) liveTrading.draftChanged();
        if (underlying != null) underlying.until(lastDay());
        updateEstimate();
    }

    /** The last day of the order; null when it counts today only. */
    private LocalDate lastDay() {
        return switch (validity.getValue()) {
            case GOOD_TILL_DATE -> validUntil.getValue();
            case END_OF_MONTH -> LocalDate.now().with(TemporalAdjusters.lastDayOfMonth());
            case GOOD_TILL_CANCELLED -> UnderlyingPrices.OPEN;
            case null, default -> null;
        };
    }

    /**
     * Let the ticket show what the trading system knows about the draft: the environment (demo,
     * simulation or live), the fee by the price list and, for a sale, the free pieces and the remainder.
     */
    public void attachTrading(com.aresstack.aitrader.application.trading.desk.TradingDesk desk) {
        trading = desk;
        tradingMode.getChildren().setAll(demo.ui.fx.trading.TradingUi.modeBadge(desk.mode()));
        showDesk();
        updateEstimate();
    }

    /** @param open shows the fees of the bank and then runs what it is given */
    public void attachFees(Consumer<Runnable> open) {
        feesPage = open;
        updateEstimate();
    }

    /** Exchange rates, so that an order in a foreign currency can be compared with the cash in the account. */
    public void attachRates(CurrencyRates service) {
        rates = service;
        reviewer = new ReviewOrderDraft(service);
        updateEstimate();
    }

    private void updateTradingNote(Optional<OrderDraft> draft, Optional<BigDecimal> value, Optional<Money> accountValue) {
        if (practising()) {
            // Fee and free pieces of the bank's depot say nothing about the practice account.
            tradingNote.setVisible(false);
            feesLink.setVisible(false);
            return;
        }
        if (trading == null) return;
        String text = "";
        try {
            BigDecimal size = draft.map(OrderDraft::quantity).orElse(null);
            text = demo.ui.fx.trading.OrderTicketNote.describe(trading, picker.instrument(), picker.listing(), side(), type.getValue(),
                    size, value.orElse(null), accountValue.orElse(null));
        } catch (RuntimeException ignored) {
            // The note is an addition; the ticket works without it.
        }
        tradingNote.setText(text);
        tradingNote.setVisible(!text.isBlank());
        feesLink.setVisible(feesPage != null && text.contains(demo.ui.fx.trading.OrderTicketNote.FEE + demo.ui.fx.trading.TradingText.UNKNOWN));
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
        costPreview.setText(OrderCostText.describe(preview, rates));
        costPreview.setVisible(!(preview instanceof EstimateOrderCosts.Preview.NotRequested));
    }

    /** Show conditional fields only when the selected form needs them. */
    private void updateFields() {
        if (fields.getChildren().isEmpty()) return;
        OrderDraft.Type selected = type.getValue();
        boolean hasType = selected != null;
        showRow(limitRow, hasType && selected.requiresLimit());
        showRow(stopRow, hasType && selected.requiresStop());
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
        // In practice a purchase is to end somewhere; everything else is the bank's order after the order.
        boolean ending = practising() && side() == OrderDraft.Side.BUY;
        followUp.setText(ending ? "Gleich Ziel und Stopp festlegen" : "Folgeorder nach Ausführung");
        ((Label) rowLabels.get(row(followUpType))).setText(ending ? "Verkauf" : "Folgeorder");
        ((Label) rowLabels.get(row(followUpLimit))).setText(ending ? "Preis" : "Folge-Preis");
        followUpSide.setText(side() == OrderDraft.Side.BUY ? "Verkauf, gleiche Menge" : "Kauf, gleiche Menge");
        // The row is called "Verkauf" then, and a narrow ticket needs the room to name what ends it.
        followUpSide.setVisible(!ending);
        followUpSide.setManaged(!ending);
        followUpType.setTooltip(ending ? new Tooltip("Verkauft wird die gleiche Menge") : null);
        followUpLimit.setVisible(next != null && next.requiresLimit());
        followUpLimit.setManaged(followUpLimit.isVisible());
        followUpStop.setVisible(next != null && next.requiresStop());
        followUpStop.setManaged(followUpStop.isVisible());
        boolean exit = practising() && side() == OrderDraft.Side.BUY && next != OrderDraft.Type.STOP_LIMIT;
        followUpLimit.setPromptText(exit ? "Ziel" : "Limit");
        boolean followUpPriced = followUpShown && (followUpLimit.isVisible() || followUpStop.isVisible());
        showRow(row(followUpLimit), followUpPriced);
        showRow(followUpUnderlying, followUpPriced && underlying != null && underlying.presentProperty().get());
    }

    private void connectionChanged(ConnectionController.State state) {
        demo.ui.fx.connection.StaleData.mark(quote, state == ConnectionController.State.RECONNECTING);
        if (state == ConnectionController.State.CONNECTED) {
            picker.askAgain();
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
        showDates();
        showForm();
        // Remember the form before the temporary unknown state, so a reload (e.g. after a
        // reconnect) restores what the returned capabilities still allow.
        FormSelection pending = instrument == null ? form() : turnTo(instrument);
        if (underlying != null) underlying.show(instrument);
        if (listing != null) enteredAt = listing;
        if (practising()) {
            // The practice account takes every form at every venue; there is nothing to load.
            offer(PRACTICE_FORMS.capabilities(listing), pending);
        } else {
            capabilities = OrderCapabilities.unknown(listing == null ? "Handelsplatz auswählen."
                    : "Ordermöglichkeiten werden geladen …");
            applyOptions();
            FormSelection meanwhile = form();
            if (listing != null) worker.submit(() -> loadCapabilities(version, listing, pending, meanwhile));
        }
        if (listing == null) return;
        worker.submit(() -> subscribeQuote(version, listing));
    }

    private void comesFrom(String idea) {
        origin = idea;
        if (practice != null) practice.origin(idea);
    }

    /**
     * Another instrument starts with an empty ticket, and one begun before finds its order again.
     *
     * @return the form to offer now
     */
    private FormSelection turnTo(Instrument now) {
        Instrument before = enteredFor;
        if (before != null && now.id().equals(before.id())) return form();
        Listing at = enteredAt;
        enteredFor = now;
        enteredAt = null;
        // What was entered before any instrument was chosen is meant for the first one.
        if (before == null) return form();
        Begun order = begun.remove(now.id());
        begun.values().removeIf(old -> old.since().plus(BEGUN_KEPT).isBefore(Instant.now()));
        if (!gone && numbers().stream().anyMatch(this::filled)) {
            begun.put(before.id(), new Begun(before, at, Instant.now(), origin, side(), form(),
                    numbers().stream().map(TextField::getText).toList(), validUntil.getValue()));
        }
        comesFrom("");
        numbers().forEach(TextField::clear);
        followUp.setSelected(false);
        status.setText("");
        gone = false;
        if (order != null) resume(order);
        showUnfinished();
        return order == null ? form() : order.form();
    }

    private void resume(Begun order) {
        comesFrom(order.origin());
        (order.side() == OrderDraft.Side.SELL ? sell : buy).setSelected(true);
        restore(order.form());
        validUntil.setValue(order.validUntil());
        for (int i = 0; i < order.numbers().size(); i++) numbers().get(i).setText(order.numbers().get(i));
    }

    private Optional<Begun> lastBegun() {
        return begun.values().stream().reduce((earlier, later) -> later);
    }

    private void showUnfinished() {
        Begun order = lastBegun().orElse(null);
        unfinished.setVisible(order != null);
        if (order == null) return;
        unfinished.setText("Angefangene Order: " + order.instrument().name());
        String pieces = order.numbers().get(0);
        unfinished.setTooltip(new Tooltip(order.instrument().name() + "\n" + (order.side() == OrderDraft.Side.SELL ? "Verkauf" : "Kauf")
                + (pieces.isBlank() ? "" : ", " + pieces + " Stück") + "\nEin Klick bringt die Eingaben zurück."));
    }

    private List<TextField> numbers() {
        return List.of(quantity, limit, stop, trailing, followUpLimit, followUpStop);
    }

    /** Whether the user sees a number in this field; one in a hidden row belongs to a form no longer chosen. */
    private boolean filled(TextField number) {
        for (Node step = number; step != null && step != fields; step = step.getParent()) if (!step.isVisible()) return false;
        return !number.getText().isBlank();
    }

    /** An order the user has not finished; {@code numbers} in the order of {@link #numbers()}. */
    private record Begun(Instrument instrument, Listing listing, Instant since, String origin, OrderDraft.Side side, FormSelection form,
                         List<String> numbers, LocalDate validUntil) {
    }

    private FormSelection form() {
        return new FormSelection(type.getValue(), validity.getValue(), restriction.getValue(),
                trailingUnit.getValue(), followUp.isSelected(), followUpType.getValue());
    }

    /** Offer these forms and keep what was chosen as far as it is still possible. */
    private void offer(OrderCapabilities offered, FormSelection chosen) {
        capabilities = offered;
        applyOptions();
        restore(chosen);
        inputChanged();
    }

    private record FormSelection(OrderDraft.Type type, OrderDraft.Validity validity, OrderDraft.Restriction restriction,
                                 TrailingOffset.Unit trailingUnit, boolean followUp, OrderDraft.Type followUpType) {
        /** These choices, but what the user or a prepared draft has changed since {@code shown} counts for more. */
        FormSelection with(FormSelection shown, FormSelection now) {
            return new FormSelection(later(type, shown.type, now.type), later(validity, shown.validity, now.validity),
                    later(restriction, shown.restriction, now.restriction), later(trailingUnit, shown.trailingUnit, now.trailingUnit),
                    later(followUp, shown.followUp, now.followUp), later(followUpType, shown.followUpType, now.followUpType));
        }

        private static <T> T later(T before, T shown, T now) {
            return java.util.Objects.equals(shown, now) ? before : now;
        }
    }

    /**
     * Read-only lookup; a failure leaves the capabilities unknown instead of guessing.
     *
     * @param pending   what was chosen before
     * @param meanwhile what the form shows until the answer is there
     */
    private void loadCapabilities(long version, Listing listing, FormSelection pending, FormSelection meanwhile) {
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
            offer(result, pending.with(meanwhile, form()));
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
        showPrices();
        bid.setDisable(snapshot == null || snapshot.bid().isEmpty());
        ask.setDisable(snapshot == null || snapshot.ask().isEmpty());
        if (snapshot == null) {
            quote.setText("");
        } else {
            String age = InstrumentText.priceAge(snapshot.quality());
            quote.setText(snapshot.last().map(value -> "Letzter " + OrderText.price(value.price()) + " · " + moment(value.time()) + " Uhr")
                    .orElse("Noch kein Kurs") + (age.isEmpty() ? "" : " · " + age));
        }
        updateEstimate();
    }

    /** Bid and ask as buttons; a narrow ticket keeps the pieces they are for in the tooltip. */
    private void showPrices() {
        showPrice(bid, "Geld", lastQuote == null ? Optional.empty() : lastQuote.bid());
        showPrice(ask, "Brief", lastQuote == null ? Optional.empty() : lastQuote.ask());
    }

    private void showPrice(Button button, String name, Optional<MarketDataSnapshot.Quote> value) {
        String pieces = value.map(MarketDataSnapshot.Quote::size).map(OrderText::quantity).orElse("");
        String text = name + " " + value.map(found -> OrderText.price(found.price())).orElse("–");
        button.setText(pieces.isEmpty() || getWidth() > 0 && getWidth() < ROOM_FOR_SIZES ? text : text + " × " + pieces);
        button.getTooltip().setText(name + "kurs als Limit übernehmen" + (pieces.isEmpty() ? "" : "\n" + pieces + " Stück zu diesem Preis"));
    }

    /** The time of a price; the day too when it is not of today. */
    private static String moment(Instant time) {
        java.time.LocalDateTime local = java.time.LocalDateTime.ofInstant(time, ZoneId.systemDefault());
        return (local.toLocalDate().equals(LocalDate.now()) ? QUOTE_TIME : QUOTE_DAY).format(local);
    }

    /** Recompute the live summary below the form without showing validation errors. */
    private void updateEstimate() {
        cheaper.refresh();
        if (practice != null) practice.refresh();
        if (practising()) {
            updateTradingNote(Optional.empty(), Optional.empty(), Optional.empty());
            return;
        }
        available.setText(availableText());
        Optional<OrderDraft> draft = draft(false);
        if (draft.isEmpty()) {
            estimate.setText("");
            outlook.setText("");
            updateTradingNote(draft, Optional.empty(), Optional.empty());
            return;
        }
        ReviewOrderDraft.Review result = reviewer.review(draft.get(), lastQuote, List.copyOf(cash), LocalDate.now());
        updateTradingNote(draft, charged(result), result.accountValue());
        estimate.setText(OrderReviewText.value(result).map(value -> "Kurswert ca. " + value + " (ohne Kosten und Steuern)").orElse(""));
        OrderOutlook comes = outlook(draft.get());
        outlook.setText(OutlookText.of(comes, draft.get().listing().currency()));
        outlook.getTooltip().setText(side() == OrderDraft.Side.BUY ? OutlookText.meaning(comes)
                : OutlookText.meaning(comes, "Erlös nach der Verkaufsgebühr, minus Einstand laut Depot, vor Steuern."));
    }

    private OrderOutlook outlook(OrderDraft order) {
        PracticeExit ends = wished();
        try {
            return BankOutlook.of(trading, rates, accounts == null ? null : accounts.portfolioProperty().get(), picker.instrument(), order,
                    ends.target(), ends.stop(), market(order.side()));
        } catch (RuntimeException ignored) {
            // The line is an addition; the ticket works without it.
            return OrderOutlook.UNKNOWN;
        }
    }

    /** The value the fee is charged for: less than the limit says when the order is executed at once and below it. */
    private Optional<BigDecimal> charged(ReviewOrderDraft.Review result) {
        OrderDraft order = result.draft();
        return result.estimatedValue().flatMap(value -> result.referencePrice())
                .map(price -> CheaperOrder.charged(order, price, market(order.side())).multiply(order.quantity()).multiply(order.listing().priceFactor()));
    }

    /** A slightly larger order that saves the fee, as far as the pieces or the money are there for it. */
    private Optional<CheaperOrder.Offer> cheaper() {
        Optional<OrderDraft> entered = trading == null || picker.instrument() == null ? Optional.empty() : draft(false);
        if (entered.isEmpty()) return Optional.empty();
        OrderDraft order = entered.get();
        boolean buying = order.side() == OrderDraft.Side.BUY;
        try {
            BigDecimal price = reviewer.review(order, lastQuote, List.of(), LocalDate.now()).referencePrice().orElse(null);
            BigDecimal there = practising() ? practice.there(order)
                    : buying ? cash.stream().filter(entry -> entry.amount() != null && order.listing().currency().equalsIgnoreCase(entry.currency()))
                            .map(AccountCash::amount).findFirst().orElse(null)
                    : trading.costs().holdings(trading.data().account(), order.listing().instrumentId()).free().orElse(null);
            return demo.ui.fx.trading.CheaperOrderLink.offer(trading, picker.instrument(), order, price, market(order.side()), there);
        } catch (RuntimeException ignored) {
            // The offer is an addition; the ticket works without it.
            return Optional.empty();
        }
    }

    /** What a piece costs or brings now; null while there is no price. */
    private BigDecimal market(OrderDraft.Side side) {
        if (lastQuote == null) return null;
        return (side == OrderDraft.Side.BUY ? lastQuote.ask() : lastQuote.bid()).or(lastQuote::last).map(MarketDataSnapshot.Quote::price).orElse(null);
    }

    private String availableText() {
        Listing listing = picker.listing();
        if (listing == null) return "";
        // An order in a currency the account does not hold is paid from the cash there is.
        List<AccountCash> stated = cash.stream().filter(entry -> entry.amount() != null).toList();
        List<AccountCash> matching = stated.stream().filter(entry -> listing.currency().equalsIgnoreCase(entry.currency())).limit(1).toList();
        return (matching.isEmpty() ? stated : matching).stream().map(entry -> money(entry.amount()) + " " + entry.currency())
                .reduce((one, other) -> one + ", " + other).map(amounts -> "Verfügbares Guthaben: " + amounts).orElse("");
    }

    private void preview() {
        Optional<OrderDraft> draft = draft(true);
        if (draft.isEmpty()) return;
        ReviewOrderDraft.Review result = reviewer.review(draft.get(), lastQuote, List.copyOf(cash), LocalDate.now(),
                capabilities);
        String instrumentName = picker.instrument() == null
                ? draft.get().listing().instrumentId() : picker.instrument().name();
        review.setText(described(result, instrumentName));
        review.setVisible(true);
        status.setText("");
    }

    /** The order in words, with the fee the ticket shows for it. */
    private String described(ReviewOrderDraft.Review result, String instrumentName) {
        String fee = tradingNote.getText().lines().filter(line -> line.startsWith(demo.ui.fx.trading.OrderTicketNote.FEE)
                && !line.contains(demo.ui.fx.trading.TradingText.UNKNOWN)).findFirst().orElse("");
        return OrderReviewText.describe(result, instrumentName, side -> side == OrderDraft.Side.BUY ? "Kauf" : "Verkauf", OrderReviewText::typeName, fee);
    }

    /** What comes first is asked for first: without a security there is no venue to choose. */
    private void requireVenue() {
        if (picker.instrument() == null) throw new IllegalArgumentException("Zuerst ein Wertpapier auswählen.");
        if (picker.listing() == null) throw new IllegalArgumentException("Handelsplatz auswählen.");
    }

    /** Listing, side and quantity for a quote request; limit, stop and validity do not apply. */
    private Optional<OrderDraft> quoteDraft() {
        try {
            requireVenue();
            return Optional.of(new OrderDraft(picker.listing(), side(), OrderDraft.Type.MARKET,
                    decimal(quantity, "Menge"), null, null, null));
        } catch (IllegalArgumentException failure) {
            remark(OrderReviewText.inputError(failure));
            return Optional.empty();
        }
    }

    private Optional<OrderDraft> draft(boolean report) {
        try {
            requireVenue();
            OrderDraft.Type selected = type.getValue();
            if (selected == null) throw new IllegalArgumentException("Kein Ordertyp an diesem Handelsplatz verfügbar.");
            BigDecimal size = decimal(quantity, "Menge");
            if (size == null) throw new IllegalArgumentException("Menge angeben.");
            OrderDraft.Builder builder = priced(selected, size)
                    .validity(validity.getValue())
                    .validUntil(validity.getValue() == OrderDraft.Validity.GOOD_TILL_DATE ? validUntil.getValue() : null)
                    .restriction(restriction.isVisible() ? restriction.getValue() : OrderDraft.Restriction.NONE);
            if (followUp.isSelected() && !exits()) builder.followUp(followUpDraft(size));
            if (exits()) exit();
            return Optional.of(builder.build());
        } catch (IllegalArgumentException failure) {
            if (report) remark(OrderReviewText.inputError(failure));
            return Optional.empty();
        }
    }

    /** An order with the prices its type asks for. */
    private OrderDraft.Builder priced(OrderDraft.Type selected, BigDecimal size) {
        OrderDraft.Builder builder = OrderDraft.builder(picker.listing(), side(), selected, size)
                .limit(selected.requiresLimit() ? decimal(limit, "Limit") : null)
                .stop(selected.requiresStop() ? decimal(stop, "Stopp") : null);
        if (!selected.requiresTrailingOffset()) return builder;
        BigDecimal distance = decimal(trailing, "Trailing-Abstand");
        if (distance == null) throw new IllegalArgumentException("Trailing offset is required.");
        if (trailingUnit.getValue() == null) throw new IllegalArgumentException("Trailing-Einheit wählen.");
        return builder.trailingOffset(new TrailingOffset(distance, trailingUnit.getValue()));
    }

    /** What an amount of money is to buy: the order as entered, over one piece; at the present price while one of its own is missing. */
    private OrderDraft piece() {
        try {
            return priced(type.getValue() == null ? OrderDraft.Type.MARKET : type.getValue(), BigDecimal.ONE).build();
        } catch (IllegalArgumentException incomplete) {
            return priced(OrderDraft.Type.MARKET, BigDecimal.ONE).build();
        }
    }

    /** Whether the purchase is to be sold again at a target and a stop, of which only one can happen. */
    private boolean exits() {
        return practising() && followUp.isSelected() && side() == OrderDraft.Side.BUY && followUpType.getValue() == OrderDraft.Type.OCO;
    }

    /** Target and stop of a practice purchase; null without them. */
    private PracticeExit exit() {
        if (!exits()) return null;
        BigDecimal target = decimal(followUpLimit, "Ziel");
        BigDecimal below = decimal(followUpStop, "Stopp");
        if (target == null || below == null) throw new IllegalArgumentException("Ziel und Stopp angeben.");
        return new PracticeExit(below, target);
    }

    /** Follow-up on the same listing in the opposite direction with the same quantity. */
    private OrderDraft followUpDraft(BigDecimal size) {
        OrderDraft.Type next = followUpType.getValue();
        if (next == null) throw new IllegalArgumentException("Ordertyp der Folgeorder wählen.");
        OrderDraft.Side opposite = side() == OrderDraft.Side.BUY ? OrderDraft.Side.SELL : OrderDraft.Side.BUY;
        return OrderDraft.builder(picker.listing(), opposite, next, size)
                .limit(next.requiresLimit() ? decimal(followUpLimit, "Folge-Limit") : null)
                .stop(next.requiresStop() ? decimal(followUpStop, "Folge-Stopp") : null)
                // A stop that vanished in the evening would protect nothing.
                .validity(practising() ? OrderDraft.Validity.GOOD_TILL_CANCELLED : null)
                .build();
    }

    /** Parse German or plain decimal input such as "1.234,5", "1.000" or "1234.5". */
    static BigDecimal decimal(TextField field, String label) {
        try {
            return Numbers.read(field.getText()).orElse(null);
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
        if (accounts != null) {
            accounts.selectedProperty().removeListener(accountListener);
            accounts.portfolioProperty().removeListener(holdingsListener);
        }
        if (accountChooser != null) accountChooser.close();
        if (practice != null) practice.close();
        if (dates != null) dates.close();
        if (underlying != null) underlying.close();
        if (shareOffer != null) shareOffer.close();
        quoteVersion++;
        retireQuote();
        costs.close();
        cheaper.close();
        costWorker.shutdown();
        costCalls.shutdown();
        if (liveTrading != null) liveTrading.close();
        picker.close();
        worker.shutdown();
    }
}
