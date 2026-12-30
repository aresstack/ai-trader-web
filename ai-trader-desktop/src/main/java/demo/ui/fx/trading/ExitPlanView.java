package demo.ui.fx.trading;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.VenueProceeds;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.TableColumns;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Selling in parts: what the planned sales bring in, what they cost and what becomes of the rest. It opens with what
 * the plan or the depot says, so there is a result before anything was typed. Every change recalculates at once;
 * while a new answer is on its way the old figures are hidden, so nothing shown belongs to other
 * inputs. A planned sale is shown as planned, never as realised, and nothing here sends an order.
 */
public final class ExitPlanView extends VBox implements AutoCloseable {
    /** A planned sale the user wants to take over into the order ticket. */
    public record TicketRequest(BigDecimal quantity, BigDecimal limit) {
    }

    /**
     * What the plan says about its own purchase; it stands in the fields until the user writes something else.
     *
     * @param quantity pieces the plan buys
     * @param price    what one of them costs
     * @param costs    fees of the purchase; {@code null} when unknown
     * @param target   price of one piece at the target
     * @param stop     price of one piece at the stop, for the pieces that are kept
     */
    public record Suggestion(BigDecimal quantity, BigDecimal price, BigDecimal costs, BigDecimal target, BigDecimal stop) {
        private ExitPlanInput input() {
            return new ExitPlanInput(quantity, price, costs, false, List.of(), List.of(sale(quantity)), stop, null, null, VolumeOperator.GT, null, null);
        }

        /** Half of what is held goes at the target. */
        private ExitPlanInput.Sale sale(BigDecimal held) {
            BigDecimal half = held.compareTo(BigDecimal.TWO) < 0 ? held : held.divide(BigDecimal.TWO, 0, RoundingMode.UP);
            return new ExitPlanInput.Sale(half, target, OrderIntent.PARTIAL_PROFIT);
        }
    }

    private final TradingDesk desk;
    private final ExitPlanModel model;
    private final ExitPlanStore store;
    private final Async async, rates;
    private final PauseTransition debounce = new PauseTransition(Duration.millis(150));

    private final TextField quantity = amount("exit-quantity", "Stück", 80, "So viele Stück hast du oder willst du kaufen.");
    private final TextField entry = amount("exit-entry", "Kaufkurs", 80, "Was ein Stück gekostet hat, ohne Gebühren");
    private final TextField purchaseCosts = amount("exit-purchase-costs", "0,00", 70, "Was der Kauf insgesamt an Gebühren gekostet hat");
    private final Label origin = TradingUi.muted("");
    private final Label holdingsLine = TradingUi.muted("");
    private final TextField bid = amount("exit-bid", "aus Kurs", 80, "Zu diesem Kurs kannst du gerade verkaufen. Leer lassen, dann gilt der aktuelle Geldkurs.");
    private final Label bidSource = TradingUi.muted("");
    private final VBox executedRows = new VBox(2);
    private final VBox plannedRows = new VBox(2);
    private final TextField stress = amount("exit-stress", "Kurs", 80, "Was die übrigen Stücke wert sind, wenn es schlecht läuft, zum Beispiel am Stopp");
    private final ComboBox<VolumeOperator> operator = new ComboBox<>();
    private final TextField threshold = amount("exit-threshold", "Betrag", 80, "Manche Banken verlangen ab einem bestimmten Betrag weniger. Hier trägst du ein, was jeder Verkauf mindestens bringen soll.");
    private final TextField buffer = amount("exit-buffer", "Betrag", 80, "So viel soll jeder Verkauf über der Grenze liegen, falls der Kurs noch etwas fällt.");
    private final TextField target = amount("exit-target", "Betrag", 80, "Was nach allen Gebühren mindestens übrig bleiben soll");
    private final GridPane rules = TradingUi.form();
    private final ToggleButton more = new ToggleButton("Eigene Vorgaben");

    private final TableView<SaleLeg> legs = new TableView<>();
    private TableColumns columns;
    private TableColumn<SaleLeg, String> ownRule;
    private final BigFigure totalNet = new BigFigure("exit-total-net", "Nach Gebühren");
    private final BigFigure remainder = new BigFigure("exit-remainder", "Rest");
    private final BigFigure breakEven = new BigFigure("exit-break-even", "Rest ohne Verlust ab");
    private final Label realised = figure("exit-realised");
    private final Label totalGross = figure("exit-total-gross");
    private final HBox realisedLine = pair("Schon verdient", realised);
    private final Label kept = TradingUi.muted("");
    private final Label conflict = new Label();
    private final Label tariff = new Label();
    private final Hyperlink tariffLink = new Hyperlink("Gebühren deiner Bank");
    private final VBox alternatives = new VBox(2);
    private final VBox findings = TradingUi.findings("exit-findings");
    private final VBox result = new VBox(6);
    private final Label pending = TradingUi.muted("");
    private final List<Label> units = new ArrayList<>();

    private final List<SaleRow> executed = new ArrayList<>();
    private final List<SaleRow> planned = new ArrayList<>();
    /** What the depot holds of the product and what a piece of it has cost there, in the currency of the venue. */
    private record Held(BigDecimal quantity, BigDecimal paid, String from) {
    }

    private ExitPlanModel.Product product;
    private Suggestion suggestion;
    private Held held;
    private String storeKey;
    private String instrumentId = "";
    private Subscription quoteSubscription = () -> { };
    private Subscription accountSubscription = () -> { };
    private Sourced<BigDecimal> quoteBid = Sourced.unavailable("", "Kein Geldkurs.");
    private boolean manualPosition = true;
    /** Nothing here was written by the user yet, so nothing is kept either. */
    private boolean untouched = true;
    private boolean loading;
    private boolean closed;
    private Consumer<TicketRequest> onTicket;
    private ExitPlanModel.Result last;

    public ExitPlanView(TradingDesk desk, ExitPlanStore store) {
        this.desk = desk;
        this.model = new ExitPlanModel(desk.costs());
        this.store = store;
        this.async = new Async(desk.environment().worker());
        this.rates = new Async(desk.environment().worker());
        this.venueAsync = new Async(desk.environment().worker());
        getStyleClass().add("exit-plan");
        setSpacing(8);
        setId("exit-plan");

        operator.getItems().setAll(VolumeOperator.GT, VolumeOperator.GTE);
        operator.setValue(VolumeOperator.GT);
        operator.setId("exit-operator");
        operator.setAccessibleText("Mehr als dieser Betrag oder mindestens so viel");
        operator.setMinWidth(Region.USE_PREF_SIZE);
        operator.setCellFactory(list -> operatorCell());
        operator.setButtonCell(operatorCell());
        operator.valueProperty().addListener((observable, before, after) -> changed());
        holdingsLine.setId("exit-holdings");
        origin.setMinWidth(Region.USE_PREF_SIZE);

        FlowPane holding = new FlowPane(8, 4, line(quantity, words("Stück, gekauft zu"), entry, unit()), line(words("Gebühren"), purchaseCosts, unit("€")), origin);
        holding.setAlignment(Pos.CENTER_LEFT);

        IconButton addExecuted = new IconButton(Icons.PLUS, "Einen Verkauf eintragen, der schon gelaufen ist");
        addExecuted.setId("exit-add-executed");
        addExecuted.setOnAction(event -> addRow(executed, executedRows, false, null));
        IconButton addPlanned = new IconButton(Icons.PLUS, "Weiteren Verkauf planen");
        addPlanned.setId("exit-add-planned");
        AdvisorMay.press(addPlanned).setOnAction(event -> addRow(planned, plannedRows, true, null));

        TradingUi.row(rules, "Geldkurs", line(bid, unit(), bidSource));
        TradingUi.row(rules, "Rest zum Kurs von", line(stress, unit()));
        TradingUi.row(rules, "Jeder Verkauf bringt", line(operator, threshold, unit()));
        TradingUi.row(rules, "Sicherheit dazu", line(buffer, unit()));
        TradingUi.row(rules, "Übrig bleiben sollen", line(target, unit()));
        TradingUi.row(rules, "Schon verkauft", new VBox(2, executedRows, addExecuted));
        rules.setId("exit-rules");
        rules.managedProperty().bind(rules.visibleProperty());
        rules.visibleProperty().bind(more.selectedProperty());
        more.setId("exit-more");
        more.getStyleClass().setAll("plan-page");
        more.setTooltip(PlanPriceField.tip("Kurs für den Rest, Mindestbetrag je Verkauf und was schon verkauft ist"));

        buildTable();
        conflict.setId("exit-conflict");
        conflict.setWrapText(true);
        conflict.getStyleClass().add("trading-finding-warning");
        tariff.setId("exit-tariff");
        tariff.setWrapText(true);
        kept.setId("exit-remainder-worth");
        for (Label label : List.of(conflict, tariff, kept, holdingsLine)) hideWhenEmpty(label);
        alternatives.setId("exit-alternatives");
        alternatives.managedProperty().bind(alternatives.visibleProperty());
        tariffLink.setId("exit-tariff-open");
        tariffLink.getStyleClass().add("quiet-link");
        tariffLink.setTooltip(PlanPriceField.tip("Das Preisverzeichnis ansehen und bestätigen, mit dem hier gerechnet wird"));
        tariffLink.setOnAction(event -> TariffView.open(getScene() == null ? null : getScene().getWindow(), desk.mode(),
                desk.environment().clock(), this::recalculateNow));
        venues.setId("exit-venues");
        venues.managedProperty().bind(venues.visibleProperty());
        venues.setVisible(false);
        HBox figures = new HBox(20, totalNet, remainder, breakEven);
        FlowPane gross = new FlowPane(16, 2, pair("Vor Gebühren", totalGross), realisedLine);
        result.getChildren().addAll(figures, gross, kept, conflict, legs, alternatives, venues, findings, new FlowPane(10, 2, tariff, tariffLink));
        result.setId("exit-result");
        pending.setId("exit-pending");

        HBox tools = new HBox(6, addPlanned, more);
        tools.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(holding, holdingsLine, plannedRows, tools, rules, pending, result);
        for (TextField field : List.of(quantity, entry, purchaseCosts, bid, stress, threshold, buffer, target)) {
            field.textProperty().addListener((observable, before, after) -> changed());
        }
        quantity.textProperty().addListener((observable, before, after) -> {
            if (!loading) markManual();
        });
        entry.textProperty().addListener((observable, before, after) -> {
            if (!loading) markManual();
        });
        debounce.setOnFinished(event -> recalculate());
        showResult(null);
    }

    private static TextField amount(String id, String prompt, double width, String tip) {
        TextField field = TradingUi.field(id, prompt, width);
        field.setMaxWidth(width);
        field.setAlignment(Pos.CENTER_RIGHT);
        field.setTooltip(PlanPriceField.tip(tip));
        return field;
    }

    private static Label figure(String id) {
        Label label = new Label(TradingText.MISSING);
        label.setId(id);
        return label;
    }

    private static Label words(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    /** The currency of the prices, which follows the venue. */
    private Label unit() {
        Label label = words("€");
        units.add(label);
        return label;
    }

    private static Label unit(String text) {
        return words(text);
    }

    private static HBox line(Node... nodes) {
        HBox box = new HBox(6, nodes);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static HBox pair(String name, Label value) {
        return line(words(name), value);
    }

    private static void hideWhenEmpty(Label label) {
        label.managedProperty().bind(label.visibleProperty());
        label.visibleProperty().bind(label.textProperty().isNotEmpty());
    }

    private static ListCell<VolumeOperator> operatorCell() {
        return new ListCell<>() {
            @Override protected void updateItem(VolumeOperator item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : item.label());
            }
        };
    }

    private void buildTable() {
        legs.setId("exit-legs");
        TableColumn<SaleLeg, String> state = TradingUi.column(legs, "Verkauf", 90, leg -> switch (leg.state()) {
            case PLANNED -> "geplant";
            case EXECUTED -> "gelaufen";
            case STRESS -> "Rest";
        });
        TableColumn<SaleLeg, String> pieces = TradingUi.number(legs, "Stück", 60, leg -> TradingText.quantity(leg.quantity()));
        TableColumn<SaleLeg, String> price = TradingUi.number(legs, "Kurs", 60, leg -> TradingText.price(leg.price()));
        TableColumn<SaleLeg, String> volume = TradingUi.number(legs, "Bringt", 90, leg -> TradingText.money(leg.grossVolume()));
        TableColumn<SaleLeg, String> fee = TradingUi.number(legs, "Gebühr", 80, leg -> leg.fee() == null ? TradingText.UNKNOWN : leg.fee().total().map(TradingText::money).orElse(TradingText.UNKNOWN));
        TableColumn<SaleLeg, String> gross = TradingUi.number(legs, "Vor Gebühren", 100, leg -> TradingText.signed(leg.grossResult()));
        TableColumn<SaleLeg, String> net = TradingUi.number(legs, "Nach Gebühren", 100, leg -> TradingText.signed(leg.netResult()));
        TableColumn<SaleLeg, String> cheap = TradingUi.column(legs, "Günstige Gebühr", 100, leg -> TradingText.yesNo(leg.meetsTariff()));
        TableColumn<SaleLeg, String> distance = TradingUi.number(legs, "Bis dahin", 80, leg -> leg.distanceToThreshold().map(TradingText::signed).orElse(TradingText.MISSING));
        ownRule = TradingUi.column(legs, "Deine Vorgabe", 90, leg -> leg.meetsPersonalTarget().map(met -> met ? "erfüllt" : "verfehlt").orElse(TradingText.MISSING));
        columns = TableColumns.of(legs, "exit-legs").scrolls().always(state, pieces, price, net).fills(state).optional(fee, volume, ownRule, gross, cheap, distance)
                .numbers(pieces, price, volume, fee, gross, net, distance).explain(state, "Geplante Verkäufe sind noch kein Gewinn, erst gelaufene.")
                .explain(cheap, "Ob der Verkauf groß genug für die niedrigere Gebühr deiner Bank ist")
                .explain(distance, "Wie viel dieser Verkauf über oder unter der Grenze für die niedrigere Gebühr liegt")
                .explain(ownRule, "Ob der Verkauf so viel bringt, wie du unter „Eigene Vorgaben“ eingetragen hast").install();
        legs.setPlaceholder(new Label("Noch kein Verkauf geplant."));
        legs.fixedCellSizeProperty().bind(ThemeManager.get().row(24));
        legs.fixedCellSizeProperty().addListener((observable, before, height) -> measureLegs());
        legs.setSelectionModel(null);
        legs.setFocusTraversable(false);
    }

    /** Called with a planned sale the user wants in the order ticket; without a handler the action is not offered. */
    public void setOnTicket(Consumer<TicketRequest> handler) {
        onTicket = handler;
        for (SaleRow row : planned) row.ticket.setVisible(handler != null);
    }

    /** The preview for a product without a plan that says how much of it is bought. */
    public void show(ExitPlanModel.Product product, String key, String instrumentId) {
        show(product, key, instrumentId, null);
    }

    /**
     * Show the preview for a product. Inputs stored under the key come back; the account position
     * fills quantity and purchase price unless the user typed his own.
     *
     * @param key          where the inputs are kept, e.g. plan id and product
     * @param instrumentId the broker's instrument id of the product, to find it in the account; may be empty
     * @param from         what stands here as long as the user has written nothing; {@code null} for empty fields
     */
    public void show(ExitPlanModel.Product product, String key, String instrumentId, Suggestion from) {
        saveInput();
        quoteSubscription.close();
        accountSubscription.close();
        quoteSubscription = () -> { };
        accountSubscription = () -> { };
        async.invalidate();
        rates.invalidate();
        this.product = product;
        this.storeKey = key;
        this.suggestion = from;
        this.held = null;
        this.instrumentId = instrumentId == null ? "" : instrumentId;
        quoteBid = Sourced.unavailable("", "Kein Geldkurs.");
        bidSource.setText("");
        holdingsLine.setText("");
        if (product != null) units.forEach(label -> label.setText(TradingText.symbol(product.listing().currency().isBlank() ? "EUR" : product.listing().currency())));
        showResult(null);
        Optional<ExitPlanInput> written = key == null ? Optional.empty() : store.load(key);
        untouched = written.isEmpty();
        load(written.orElseGet(() -> from == null ? ExitPlanInput.empty() : from.input()));
        if (product == null) return;
        ExitPlanModel.Product shown = product;
        quoteSubscription = desk.data().followQuote(product.listing(), quote -> Async.onFx(() -> onQuote(shown, quote)), failure -> { });
        accountSubscription = desk.data().followAccount(state -> Async.onFx(() -> onAccount(shown, state)));
    }

    /** What the plan says now, e.g. once the price of its product is known. It replaces nothing the user has written. */
    void suggest(Suggestion from) {
        if (product == null || Objects.equals(from, suggestion)) return;
        suggestion = from;
        if (!untouched) return;
        load(from == null ? ExitPlanInput.empty() : from.input());
        if (held != null) fill(held);
    }

    private void onQuote(ExitPlanModel.Product shown, QuoteSnapshot quote) {
        if (closed || shown != product) return;
        quoteBid = quote.bid();
        showBid();
        recalculateSoon();
    }

    /** What the price source says beside a typed bid, or as the bid itself. */
    private void showBid() {
        bid.setPromptText(quoteBid.available() ? TradingText.price(quoteBid.value()) : "aus Kurs");
        bidSource.setText(!quoteBid.available() ? "gerade kein Kurs" : bid.getText().isBlank() ? "" : "jetzt " + TradingText.price(quoteBid.value()));
        bidSource.setTooltip(PlanPriceField.tip(quoteBid.available() ? TradingText.provenance(quoteBid) : quoteBid.note()));
    }

    private void onAccount(ExitPlanModel.Product shown, AccountState state) {
        if (closed || shown != product || instrumentId.isEmpty()) return;
        Holdings holdings = desk.costs().holdings(state, instrumentId);
        // Nothing held yet is the usual case for a plan and no news.
        holdingsLine.setText(holdings.confirmedFlat() ? "" : "Im Depot: " + TradingText.holdings(holdings));
        if (!state.positionsKnown()) return;
        Optional<AccountPosition> position = state.positions().stream()
                .filter(candidate -> instrumentId.equals(candidate.instrumentId())).findFirst();
        if (position.isEmpty() || !(manualPosition && quantity.getText().isBlank() || !manualPosition)) return;
        AccountPosition found = position.get();
        String currency = shown.listing().currency();
        if (found.averageCost() == null || currency.isBlank() || "EUR".equals(currency)) {
            fromDepot(new Held(found.quantity(), found.averageCost(), "aus deinem Depot"));
            return;
        }
        // The depot counts what was paid in euro, the sale here is counted in the currency of the venue.
        rates.run(() -> desk.data().fxRate("EUR", currency), rate -> {
            if (shown != product) return;
            fromDepot(rate.available() ? new Held(found.quantity(), found.averageCost().multiply(rate.value()).setScale(4, RoundingMode.HALF_UP), "aus deinem Depot, umgerechnet")
                    : new Held(found.quantity(), null, "aus deinem Depot"));
        }, failure -> fromDepot(new Held(found.quantity(), null, "aus deinem Depot")));
    }

    private void fromDepot(Held now) {
        // The depot reports itself again and again; only another position changes what stands here.
        if (now.equals(held) && !manualPosition) return;
        held = now;
        fill(now);
    }

    /** The depot knows the average cost only; several purchases are one lot here until the history is imported. */
    private void fill(Held depot) {
        loading = true;
        try {
            quantity.setText(TradingText.input(depot.quantity()));
            if (depot.paid() != null) entry.setText(TradingText.inputPrice(depot.paid()));
            manualPosition = false;
            origin.setText(depot.from());
            if (untouched) {
                purchaseCosts.setText("");
                if (suggestion != null) {
                    planned.clear();
                    plannedRows.getChildren().clear();
                    addRow(planned, plannedRows, true, suggestion.sale(depot.quantity()));
                }
            }
        } finally {
            loading = false;
        }
        recalculateSoon();
    }

    private void markManual() {
        manualPosition = true;
        origin.setText("");
    }

    private void load(ExitPlanInput input) {
        loading = true;
        try {
            quantity.setText(TradingText.input(input.quantity()));
            entry.setText(TradingText.inputPrice(input.entryPrice()));
            purchaseCosts.setText(TradingText.inputPrice(input.purchaseCosts()));
            manualPosition = input.manualPosition();
            origin.setText(input.quantity() == null || manualPosition ? "" : untouched ? "aus dem Plan" : "aus deinem Depot");
            bid.setText(TradingText.inputPrice(input.manualBid()));
            stress.setText(TradingText.inputPrice(input.stressPrice()));
            operator.setValue(input.personalOperator());
            threshold.setText(TradingText.inputPrice(input.personalThreshold()));
            buffer.setText(TradingText.inputPrice(input.safetyBuffer()));
            target.setText(TradingText.inputPrice(input.netTarget()));
            executed.clear();
            executedRows.getChildren().clear();
            planned.clear();
            plannedRows.getChildren().clear();
            for (ExitPlanInput.Sale sale : input.executed()) addRow(executed, executedRows, false, sale);
            for (ExitPlanInput.Sale sale : input.planned()) addRow(planned, plannedRows, true, sale);
            if (planned.isEmpty()) addRow(planned, plannedRows, true, null);
            // Whoever has entered something of his own sees it again without looking for it.
            more.setSelected(!input.executed().isEmpty() || input.manualBid() != null || input.personalThreshold() != null || input.safetyBuffer() != null || input.netTarget() != null);
        } finally {
            loading = false;
        }
        recalculateSoon();
    }

    /** The inputs as they stand in the fields. */
    public ExitPlanInput input() {
        return new ExitPlanInput(number(quantity), number(entry), number(purchaseCosts), manualPosition, sales(executed),
                sales(planned), number(stress), number(bid), number(threshold), operator.getValue(), number(buffer), number(target));
    }

    private static BigDecimal number(TextField field) {
        return TradingText.parse(field.getText()).orElse(null);
    }

    private static List<ExitPlanInput.Sale> sales(List<SaleRow> rows) {
        List<ExitPlanInput.Sale> sales = new ArrayList<>();
        for (SaleRow row : rows) {
            ExitPlanInput.Sale sale = new ExitPlanInput.Sale(number(row.quantity), number(row.price), row.intent.getValue());
            if (sale.quantity() != null || sale.price() != null) sales.add(sale);
        }
        return sales;
    }

    private void addRow(List<SaleRow> rows, VBox box, boolean plannedRow, ExitPlanInput.Sale sale) {
        SaleRow row = new SaleRow(plannedRow, rows.size());
        if (sale != null) {
            row.quantity.setText(TradingText.input(sale.quantity()));
            row.price.setText(TradingText.inputPrice(sale.price()));
            row.intent.setValue(sale.intent());
        }
        row.remove.setOnAction(event -> {
            rows.remove(row);
            box.getChildren().remove(row.node);
            changed();
        });
        row.ticket.setVisible(plannedRow && onTicket != null);
        row.ticket.setOnAction(event -> {
            BigDecimal pieces = number(row.quantity);
            BigDecimal limit = number(row.price);
            if (onTicket != null && pieces != null && limit != null) onTicket.accept(new TicketRequest(pieces, limit));
        });
        rows.add(row);
        box.getChildren().add(row.node);
    }

    /** Old figures disappear at once; the new ones follow after a short pause in typing. */
    private void changed() {
        if (loading) return;
        untouched = false;
        async.invalidate();
        showResult(null);
        debounce.playFromStart();
    }

    /** Something came by itself, e.g. a price: the figures stay until the new ones are there. */
    private void recalculateSoon() {
        if (last == null) showResult(null);
        debounce.playFromStart();
    }

    private final javafx.scene.layout.VBox venues = new javafx.scene.layout.VBox(2);
    private final Async venueAsync;
    private java.util.List<com.aresstack.aitrader.domain.Listing> venueListings = java.util.List.of();

    /** All venues the product trades at; with more than one the preview compares them by net proceeds. */
    public void setVenues(java.util.List<com.aresstack.aitrader.domain.Listing> listings) {
        venueListings = listings == null ? java.util.List.of() : java.util.List.copyOf(listings);
    }

    /** One line per venue for the sale of {@code pieces}; unknown bid, size or fee is said, not guessed. */
    static String venueLine(com.aresstack.aitrader.domain.trading.cost.VenueProceeds row) {
        String place = row.listing().venue() == null || row.listing().venue().isBlank() ? row.listing().exchangeId() : row.listing().venue();
        StringBuilder text = new StringBuilder(row.rank().map(rank -> rank + ". ").orElse("– ")).append(place).append(": ");
        if (row.grossProceeds().isEmpty()) return text.append("gerade kein Kurs").toString();
        text.append(row.netProceeds().map(net -> TradingText.money(net) + " nach Gebühren").orElse("Gebühr nicht bekannt"));
        text.append(", Geldkurs ").append(TradingText.price(row.bid().value()));
        if (row.coverage() == VenueProceeds.Coverage.PARTIAL) text.append(", zu diesem Kurs nur ein Teil der Stücke");
        return text.toString();
    }

    private void compareVenues(ExitPlanInput input) {
        venueAsync.invalidate();
        venues.setVisible(false);
        ExitPlanModel.Product current = product;
        java.util.List<com.aresstack.aitrader.domain.Listing> listings = venueListings;
        if (current == null || listings.size() < 2) return;
        BigDecimal pieces = input.planned().stream().map(ExitPlanInput.Sale::quantity)
                .filter(value -> value != null && value.signum() > 0).findFirst().orElse(input.quantity());
        if (pieces == null || pieces.signum() <= 0) return;
        java.time.Instant at = desk.environment().clock().instant();
        venueAsync.run(() -> com.aresstack.aitrader.application.trading.cost.VenueComparison.forSale(desk.costs(),
                listings.stream().map(desk.data()::quote).toList(), pieces, current.issuer(), current.productGroup(), at), rows -> {
            venues.getChildren().setAll(TradingUi.muted("Wo " + TradingText.quantity(pieces) + " Stück gerade am meisten bringen"));
            for (com.aresstack.aitrader.domain.trading.cost.VenueProceeds row : rows) {
                Label line = new Label(venueLine(row));
                line.setWrapText(true);
                venues.getChildren().add(line);
            }
            venues.setVisible(true);
        }, failure -> venues.setVisible(false));
    }

    /** Calculate now instead of after the typing pause, e.g. in a test. */
    public void recalculateNow() {
        debounce.stop();
        recalculate();
    }

    private void recalculate() {
        if (closed) return;
        ExitPlanInput input = input();
        saveInput();
        if (product == null) {
            showResult(ExitPlanModel.Result.none(ExitPlanModel.CODE_INPUT, "Kein Produkt gewählt."));
            return;
        }
        showBid();
        compareVenues(input);
        ExitPlanModel.Product current = product;
        Sourced<BigDecimal> currentBid = quoteBid;
        java.time.Instant at = desk.environment().clock().instant();
        async.run(() -> model.preview(current, input, currentBid, at), this::showResult,
                failure -> showResult(ExitPlanModel.Result.none(Finding.Codes.NOT_AVAILABLE,
                        failure.getMessage() == null ? "Die Kostenplanung konnte nicht rechnen." : failure.getMessage())));
    }

    private void saveInput() {
        if (storeKey == null || loading || untouched) return;
        ExitPlanInput input = input();
        if (!input.hasPosition() && input.planned().isEmpty() && input.executed().isEmpty()) return;
        try {
            store.save(storeKey, input);
        } catch (RuntimeException failure) {
            // The preview still works; only the next start will not remember the inputs.
        }
    }

    /** Every sale is in sight, whatever height the rows have. */
    private void measureLegs() {
        double height = 26 + Math.max(1, legs.getItems().size()) * legs.getFixedCellSize() + 3;
        legs.setPrefHeight(height);
        legs.setMinHeight(height);
        legs.setMaxHeight(height);
    }

    /** The newest result; {@code null} while a calculation is pending. */
    public ExitPlanModel.Result result() {
        return last;
    }

    private void showResult(ExitPlanModel.Result value) {
        last = value;
        boolean hasPlan = value != null && value.plan().isPresent();
        result.setManaged(hasPlan);
        result.setVisible(hasPlan);
        pending.setManaged(!hasPlan);
        pending.setVisible(!hasPlan);
        if (value == null) {
            pending.setText(product == null ? "Für dieses Produkt ist kein Handelsplatz bekannt." : "Wird berechnet …");
            return;
        }
        if (!hasPlan) {
            pending.setText(TradingText.findings(value.problems()));
            return;
        }
        SalePlan plan = value.plan().get();
        legs.getItems().setAll(plan.legs());
        measureLegs();
        columns.show(ownRule, number(threshold) != null);
        columns.refresh();
        boolean sold = !executed.isEmpty() && plan.legs().stream().anyMatch(leg -> leg.state() == SaleLeg.State.EXECUTED);
        realised.setText(TradingText.signed(plan.realisedGross()));
        realisedLine.setVisible(sold);
        realisedLine.setManaged(sold);
        totalGross.setText(TradingText.signed(plan.totalGross()));
        totalNet.show(plan.totalNet().map(TradingText::signed).orElse(TradingText.UNKNOWN), plan.totalNet().isPresent()
                ? "So viel bleibt, wenn alles so verkauft wird. Geplante Verkäufe sind noch kein Gewinn." : "Eine Gebühr ist nicht bekannt.",
                plan.totalNet().map(net -> net.signum()).orElse(0));
        BigDecimal left = plan.remainingQuantity();
        boolean any = left != null && left.signum() > 0;
        remainder.show(any ? TradingText.quantity(left) + " Stück" : "keiner", any ? "So viele Stücke behältst du." : "");
        kept.setText(any ? remainderText(plan, left) : "");
        showBreakEven(value);
        showConflict(plan);
        FeeTariff used = desk.costs().tariff();
        tariff.setText(used.verified() ? "" : "Die Gebühren sind noch nicht bestätigt, deshalb fehlt das Ergebnis danach.");
        List<Finding> all = new ArrayList<>(plan.findings());
        for (SaleLeg leg : plan.legs()) all.addAll(leg.findings());
        value.breakEven().ifPresent(found -> all.addAll(found.findings()));
        all.addAll(value.problems());
        String asides = all.stream().filter(finding -> finding.severity() == Finding.Severity.INFO).map(Finding::message).distinct().collect(Collectors.joining("\n"));
        tariffLink.setTooltip(PlanPriceField.tip("Das Preisverzeichnis ansehen und bestätigen, mit dem hier gerechnet wird." + (asides.isEmpty() ? "" : "\n" + asides)));
        // What is said elsewhere on this page is not said again: the split above the table, the fee in it, the missing confirmation below.
        all.removeIf(finding -> finding.severity() == Finding.Severity.INFO || finding.code().equals(Finding.Codes.SPLIT_IMPOSSIBLE)
                || finding.code().equals(Finding.Codes.BELOW_VOLUME_TARGET) || finding.code().equals(Finding.Codes.FEE_UNKNOWN) && !used.verified());
        TradingUi.show(findings, all);
    }

    private static String remainderText(SalePlan plan, BigDecimal pieces) {
        List<String> parts = new ArrayList<>();
        plan.remainderAtBid().ifPresent(worth -> parts.add("Der Rest ist jetzt " + TradingText.money(worth) + " wert"));
        plan.remainderAtStress().ifPresent(worth -> parts.add((parts.isEmpty() ? "Der Rest ist im schlechten Fall " : "im schlechten Fall ") + TradingText.money(worth) + (parts.isEmpty() ? " wert" : "")));
        Money perCent = new Money(pieces.multiply(new BigDecimal("0.01")), plan.totalGross().currency());
        return (parts.isEmpty() ? "" : String.join(", ", parts) + ". ") + "Jeder Cent Kursänderung macht dabei " + TradingText.money(perCent) + " aus.";
    }

    private void showBreakEven(ExitPlanModel.Result value) {
        if (value.remainder() == null || value.remainder().signum() == 0) {
            breakEven.show("", "Es bleibt nichts übrig.");
            return;
        }
        Optional<BreakEven> found = value.breakEven();
        if (found.isEmpty() || found.get().price().isEmpty()) {
            breakEven.show(found.isEmpty() ? TradingText.UNKNOWN : "", found.isEmpty() ? "Dafür muss die Gebühr bekannt sein." : "Kein Kurs bringt den Rest ohne Verlust nach Hause.");
            return;
        }
        BreakEven even = found.get();
        StringBuilder text = new StringBuilder("Zu diesem Kurs verkauft, kommt mit allen Verkäufen zusammen kein Verlust heraus");
        even.surplus().ifPresent(surplus -> text.append(", sondern ").append(TradingText.signed(surplus)));
        text.append(".");
        even.shortfallBelow().ifPresent(shortfall -> text.append(" Einen Kursschritt darunter sind es ").append(TradingText.signed(shortfall)).append("."));
        if (!even.gridVerified()) text.append(" Wie groß die Kursschritte an diesem Handelsplatz sind, ist nicht bestätigt.");
        breakEven.show(TradingText.price(even.price().get()), text.toString());
    }

    /**
     * Two sales that are both too small for the lower fee, and what one sale would bring instead. A position that is
     * itself too small for it has nothing to decide here, unless the user has set a sum of his own.
     */
    private void showConflict(SalePlan plan) {
        List<String> parts = new ArrayList<>();
        boolean own = number(threshold) != null;
        boolean split = !plan.splitFeasible() && (own || largeEnough(plan));
        if (split) {
            parts.add((own ? "Damit beide Verkäufe genug bringen, fehlen " : "Geteilt wird es teurer: Damit beide Verkäufe die niedrigere Gebühr bekommen, fehlen ")
                    + TradingText.quantity(plan.missingQuantity()) + " Stück.");
        }
        plan.targetGap().ifPresent(gap -> parts.add("Zu dem, was übrig bleiben soll, fehlen " + TradingText.money(gap) + "."));
        conflict.setText(String.join(" ", parts));
        conflict.setTooltip(PlanPriceField.tip(plan.findings().stream().filter(finding -> finding.code().equals(Finding.Codes.SPLIT_IMPOSSIBLE)).map(Finding::message).findFirst().orElse("")));
        alternatives.getChildren().clear();
        if (split && !plan.alternatives().isEmpty()) {
            alternatives.getChildren().add(TradingUi.muted("Oder so"));
            for (SalePlan.Alternative alternative : plan.alternatives()) {
                Label line = new Label(alternative.label() + ": " + (alternative.totalNet().isPresent() ? TradingText.signed(alternative.totalNet()) + " nach Gebühren"
                        : TradingText.signed(alternative.totalGross()) + " vor Gebühren"));
                line.setTooltip(PlanPriceField.tip("Vor Gebühren " + TradingText.signed(alternative.totalGross())));
                line.setWrapText(true);
                alternatives.getChildren().add(line);
            }
        }
        alternatives.setVisible(!alternatives.getChildren().isEmpty());
    }

    /** Whether everything sold at once at the first planned price would get the lower fee. */
    private boolean largeEnough(SalePlan plan) {
        BigDecimal held = number(quantity);
        for (SaleLeg leg : plan.legs()) {
            if (leg.state() != SaleLeg.State.PLANNED || leg.distanceToThreshold().isEmpty() || held == null) continue;
            BigDecimal border = leg.grossVolume().minus(leg.distanceToThreshold().get()).amount();
            return held.multiply(leg.price()).compareTo(border) >= 0;
        }
        return false;
    }

    @Override public void close() {
        saveInput();
        closed = true;
        debounce.stop();
        async.close();
        rates.close();
        venueAsync.close();
        quoteSubscription.close();
        accountSubscription.close();
    }

    /** One editable sale: pieces, price and, for a planned one, why it is sold. */
    private final class SaleRow {
        final TextField quantity;
        final TextField price;
        final ComboBox<OrderIntent> intent = new ComboBox<>();
        final IconButton remove = new IconButton(Icons.CLOSE, "Diesen Verkauf entfernen");
        final IconButton ticket = new IconButton(Icons.TICKET, "Order vorbereiten. Gesendet wird nichts.");
        final HBox node;

        SaleRow(boolean plannedRow, int index) {
            String prefix = plannedRow ? "exit-planned-" : "exit-executed-";
            quantity = amount(prefix + "quantity-" + index, "Stück", 80, plannedRow ? "So viele Stück sollen verkauft werden." : "So viele Stück sind verkauft.");
            price = amount(prefix + "price-" + index, "Kurs", 80, plannedRow ? "Zu diesem Kurs oder besser" : "Zu diesem Kurs wurde verkauft.");
            intent.getItems().setAll(OrderIntent.PARTIAL_PROFIT, OrderIntent.PROFIT_TARGET, OrderIntent.MANUAL_EXIT,
                    OrderIntent.RISK_EXIT, OrderIntent.THESIS_EXIT, OrderIntent.TIME_EXIT);
            intent.setValue(OrderIntent.PARTIAL_PROFIT);
            intent.setCellFactory(list -> intentCell());
            intent.setButtonCell(intentCell());
            String sale = plannedRow ? "Geplanter Verkauf: " : "Schon verkauft: ";
            quantity.setAccessibleText(sale + "Stück");
            price.setAccessibleText(sale + "Kurs");
            intent.setAccessibleText(sale + "Grund");
            intent.setVisible(plannedRow);
            intent.setManaged(plannedRow);
            ticket.setId(prefix + "ticket-" + index);
            ticket.setManaged(plannedRow);
            quantity.textProperty().addListener((observable, before, after) -> changed());
            price.textProperty().addListener((observable, before, after) -> changed());
            intent.valueProperty().addListener((observable, before, after) -> changed());
            intent.setTooltip(PlanPriceField.tip("Warum verkauft wird"));
            intent.setMinWidth(Region.USE_PREF_SIZE);
            node = line(words(plannedRow ? "Verkaufen" : "Verkauft"), quantity, words("Stück zu"), price, unit(), intent, ticket, remove);
        }

        private static ListCell<OrderIntent> intentCell() {
            return new ListCell<>() {
                @Override protected void updateItem(OrderIntent item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? "" : item.label());
                }
            };
        }
    }
}
