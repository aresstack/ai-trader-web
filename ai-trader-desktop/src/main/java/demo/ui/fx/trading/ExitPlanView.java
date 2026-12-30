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
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The exit preview of one position: what the planned sales bring in, what they cost, what stays
 * and whether profit target, fees and remainder fit together. Every change recalculates at once;
 * while a new answer is on its way the old figures are hidden, so nothing shown belongs to other
 * inputs. A planned sale is shown as planned, never as realised, and nothing here sends an order.
 */
public final class ExitPlanView extends VBox implements AutoCloseable {
    /** A planned sale the user wants to take over into the order ticket. */
    public record TicketRequest(BigDecimal quantity, BigDecimal limit) {
    }

    private final TradingDesk desk;
    private final ExitPlanModel model;
    private final ExitPlanStore store;
    private final Async async;
    private final PauseTransition debounce = new PauseTransition(Duration.millis(150));

    private final TextField quantity = TradingUi.field("exit-quantity", "Stück", 90);
    private final TextField entry = TradingUi.field("exit-entry", "Einstand", 90);
    private final TextField purchaseCosts = TradingUi.field("exit-purchase-costs", "0,00", 90);
    private final Label origin = TradingUi.muted("");
    private final Label holdingsLine = new Label();
    private final TextField bid = TradingUi.field("exit-bid", "aus Kurs", 90);
    private final Label bidSource = TradingUi.muted("");
    private final VBox executedRows = new VBox(2);
    private final VBox plannedRows = new VBox(2);
    private final TextField stress = TradingUi.field("exit-stress", "Kurs", 90);
    private final ComboBox<VolumeOperator> operator = new ComboBox<>();
    private final TextField threshold = TradingUi.field("exit-threshold", "Volumen", 90);
    private final TextField buffer = TradingUi.field("exit-buffer", "Puffer", 90);
    private final TextField target = TradingUi.field("exit-target", "Nettoziel", 90);

    private final TableView<SaleLeg> legs = new TableView<>();
    private final Label realised;
    private final Label totalGross;
    private final Label totalNet;
    private final Label remainder;
    private final Label breakEven;
    private final Label conflict;
    private final Label tariff;
    private final VBox alternatives = new VBox(2);
    private final VBox findings = TradingUi.findings("exit-findings");
    private final VBox result = new VBox(6);
    private final Label pending = TradingUi.placeholder("Position angeben, dann wird der Ausstieg durchgerechnet.");

    private final List<SaleRow> executed = new ArrayList<>();
    private final List<SaleRow> planned = new ArrayList<>();
    private ExitPlanModel.Product product;
    private String storeKey;
    private String instrumentId = "";
    private Subscription quoteSubscription = () -> { };
    private Subscription accountSubscription = () -> { };
    private Sourced<BigDecimal> quoteBid = Sourced.unavailable("", "Kein Geldkurs.");
    private boolean manualPosition = true;
    private boolean loading;
    private boolean closed;
    private Consumer<TicketRequest> onTicket;
    private ExitPlanModel.Result last;

    public ExitPlanView(TradingDesk desk, ExitPlanStore store) {
        this.desk = desk;
        this.model = new ExitPlanModel(desk.costs());
        this.store = store;
        this.async = new Async(desk.environment().worker());
        this.venueAsync = new Async(desk.environment().worker());
        getStyleClass().add("exit-plan");
        setSpacing(8);
        setId("exit-plan");

        operator.getItems().setAll(VolumeOperator.GT, VolumeOperator.GTE);
        operator.setValue(VolumeOperator.GT);
        operator.setId("exit-operator");
        operator.setCellFactory(list -> operatorCell());
        operator.setButtonCell(operatorCell());
        operator.valueProperty().addListener((observable, before, after) -> changed());
        holdingsLine.setId("exit-holdings");
        holdingsLine.setWrapText(true);

        GridPane position = TradingUi.form();
        TradingUi.row(position, "Stück", new HBox(6, quantity, origin));
        TradingUi.row(position, "Einstand je Stück", entry);
        TradingUi.row(position, "Kaufkosten gesamt", purchaseCosts);
        TradingUi.row(position, "Depot", holdingsLine);
        TradingUi.row(position, "Geldkurs", new HBox(6, bid, bidSource));

        IconButton addExecuted = new IconButton(Icons.PLUS, "Ausgeführten Verkauf eintragen");
        addExecuted.setId("exit-add-executed");
        addExecuted.setOnAction(event -> addRow(executed, executedRows, false, null));
        IconButton addPlanned = new IconButton(Icons.PLUS, "Weiteren Verkauf planen");
        addPlanned.setId("exit-add-planned");
        AdvisorMay.press(addPlanned).setOnAction(event -> addRow(planned, plannedRows, true, null));

        GridPane rules = TradingUi.form();
        TradingUi.row(rules, "Rest bewerten zu (Stresskurs)", stress);
        HBox own = new HBox(6, operator, threshold, TradingUi.muted("Volumen je Verkauf"));
        own.setAlignment(Pos.CENTER_LEFT);
        TradingUi.row(rules, "Eigene Vorgabe", own);
        TradingUi.row(rules, "Sicherheitspuffer", buffer);
        TradingUi.row(rules, "Nettoziel", target);

        buildTable();
        GridPane summary = TradingUi.form();
        realised = TradingUi.value(summary, "Realisiert (nur Ausführungen)", "exit-realised");
        totalGross = TradingUi.value(summary, "Gesamt brutto, wenn alles so ausgeführt wird", "exit-total-gross");
        totalNet = TradingUi.value(summary, "Gesamt nach Gebühren", "exit-total-net");
        remainder = TradingUi.value(summary, "Restbestand", "exit-remainder");
        breakEven = TradingUi.value(summary, "Gewinnschwelle für den Rest", "exit-break-even");
        conflict = TradingUi.value(summary, "Zielkonflikt", "exit-conflict");
        tariff = TradingUi.value(summary, "Tarif", "exit-tariff");
        alternatives.setId("exit-alternatives");
        javafx.scene.control.Hyperlink tariffLink = new javafx.scene.control.Hyperlink("Gebührentarif ansehen und bestätigen");
        tariffLink.setId("exit-tariff-open");
        tariffLink.setOnAction(event -> TariffView.open(getScene() == null ? null : getScene().getWindow(), desk.mode(),
                desk.environment().clock(), this::recalculateNow));
        venues.setId("exit-venues");
        venues.managedProperty().bind(venues.visibleProperty());
        venues.setVisible(false);
        result.getChildren().addAll(legs, summary, tariffLink, alternatives, venues, findings);
        result.setId("exit-result");
        pending.setId("exit-pending");

        getChildren().addAll(
                TradingUi.section("Position", position),
                TradingUi.section("Bereits ausgeführte Verkäufe", executedRows, addExecuted),
                TradingUi.section("Geplante Verkäufe", plannedRows, addPlanned),
                TradingUi.section("Vorgaben", rules),
                TradingUi.section("Ergebnis", pending, result));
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
        legs.getStyleClass().add("exit-legs");
        TradingUi.column(legs, "Stand", 150, leg -> switch (leg.state()) {
            case PLANNED -> "geplant, nicht realisiert";
            case EXECUTED -> "ausgeführt";
            case STRESS -> "Rest zum Stresskurs";
        });
        TradingUi.number(legs, "Stück", 70, leg -> TradingText.quantity(leg.quantity()));
        TradingUi.number(legs, "Kurs", 70, leg -> TradingText.price(leg.price()));
        TradingUi.number(legs, "Volumen", 100, leg -> TradingText.money(leg.grossVolume()));
        TradingUi.number(legs, "Abstand zur Schwelle", 120, leg -> leg.distanceToThreshold().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.column(legs, "Tarifschwelle", 90, leg -> leg.meetsTariff().map(met -> met ? "erfüllt" : "verfehlt").orElse(TradingText.MISSING));
        TradingUi.column(legs, "Eigene Vorgabe", 100, leg -> leg.meetsPersonalTarget().map(met -> met ? "erfüllt" : "verfehlt").orElse(TradingText.MISSING));
        TradingUi.column(legs, "Gebühr", 150, leg -> TradingText.fee(leg.fee()));
        TradingUi.number(legs, "Ergebnis brutto", 110, leg -> TradingText.signed(leg.grossResult()));
        TradingUi.number(legs, "Ergebnis netto", 110, leg -> TradingText.signed(leg.netResult()));
        legs.setPlaceholder(new Label("Keine Verkäufe angegeben."));
        legs.setPrefHeight(150);
        legs.setMinHeight(90);
    }

    /** Called with a planned sale the user wants in the order ticket; without a handler the action is not offered. */
    public void setOnTicket(Consumer<TicketRequest> handler) {
        onTicket = handler;
        for (SaleRow row : planned) row.ticket.setVisible(handler != null);
    }

    /**
     * Show the preview for a product. Inputs stored under the key come back; the account position
     * fills quantity and purchase price unless the user typed his own.
     *
     * @param key          where the inputs are kept, e.g. plan id and product
     * @param instrumentId the broker's instrument id of the product, to find it in the account; may be empty
     */
    public void show(ExitPlanModel.Product product, String key, String instrumentId) {
        saveInput();
        quoteSubscription.close();
        accountSubscription.close();
        quoteSubscription = () -> { };
        accountSubscription = () -> { };
        async.invalidate();
        this.product = product;
        this.storeKey = key;
        this.instrumentId = instrumentId == null ? "" : instrumentId;
        quoteBid = Sourced.unavailable("", "Kein Geldkurs.");
        bidSource.setText("");
        holdingsLine.setText("");
        showResult(null);
        load(key == null ? ExitPlanInput.empty() : store.load(key).orElse(ExitPlanInput.empty()));
        if (product == null) return;
        ExitPlanModel.Product shown = product;
        quoteSubscription = desk.data().followQuote(product.listing(), quote -> Async.onFx(() -> onQuote(shown, quote)), failure -> { });
        accountSubscription = desk.data().followAccount(state -> Async.onFx(() -> onAccount(shown, state)));
    }

    private void onQuote(ExitPlanModel.Product shown, QuoteSnapshot quote) {
        if (closed || shown != product) return;
        quoteBid = quote.bid();
        bidSource.setText(bid.getText().isBlank() ? TradingText.sourced(quoteBid) : "manuell erfasst; Kurs laut Quelle: " + TradingText.sourced(quoteBid));
        changed();
    }

    private void onAccount(ExitPlanModel.Product shown, AccountState state) {
        if (closed || shown != product || instrumentId.isEmpty()) return;
        Holdings holdings = desk.costs().holdings(state, instrumentId);
        holdingsLine.setText(TradingText.holdings(holdings));
        if (!state.positionsKnown()) return;
        Optional<AccountPosition> position = state.positions().stream()
                .filter(candidate -> instrumentId.equals(candidate.instrumentId())).findFirst();
        if (position.isEmpty() || !(manualPosition && quantity.getText().isBlank() || !manualPosition)) return;
        // The depot knows the average cost only; several purchases are one lot here until the history is imported.
        loading = true;
        try {
            quantity.setText(TradingText.input(position.get().quantity()));
            if (position.get().averageCost() != null) entry.setText(TradingText.input(position.get().averageCost()));
            manualPosition = false;
            origin.setText("aus dem Depot übernommen");
        } finally {
            loading = false;
        }
        changed();
    }

    private void markManual() {
        manualPosition = true;
        origin.setText(quantity.getText().isBlank() ? "" : "manuell erfasst");
    }

    private void load(ExitPlanInput input) {
        loading = true;
        try {
            quantity.setText(TradingText.input(input.quantity()));
            entry.setText(TradingText.input(input.entryPrice()));
            purchaseCosts.setText(TradingText.input(input.purchaseCosts()));
            manualPosition = input.manualPosition();
            origin.setText(input.quantity() == null ? "" : manualPosition ? "manuell erfasst" : "aus dem Depot übernommen");
            bid.setText(TradingText.input(input.manualBid()));
            stress.setText(TradingText.input(input.stressPrice()));
            operator.setValue(input.personalOperator());
            threshold.setText(TradingText.input(input.personalThreshold()));
            buffer.setText(TradingText.input(input.safetyBuffer()));
            target.setText(TradingText.input(input.netTarget()));
            executed.clear();
            executedRows.getChildren().clear();
            planned.clear();
            plannedRows.getChildren().clear();
            for (ExitPlanInput.Sale sale : input.executed()) addRow(executed, executedRows, false, sale);
            for (ExitPlanInput.Sale sale : input.planned()) addRow(planned, plannedRows, true, sale);
            if (planned.isEmpty()) addRow(planned, plannedRows, true, null);
        } finally {
            loading = false;
        }
        changed();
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
            row.price.setText(TradingText.input(sale.price()));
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
        async.invalidate();
        showResult(null);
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
        if (row.grossProceeds().isEmpty()) return text.append(row.coverage().label()).toString();
        text.append("Geld ").append(TradingText.price(row.bid().value())).append(", ");
        text.append(row.netProceeds().map(net -> "netto " + TradingText.money(net)).orElse("netto unbekannt"));
        text.append(" (Gebühr ").append(TradingText.fee(row.fee())).append(", ").append(row.coverage().label()).append(")");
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
            venues.getChildren().setAll(TradingUi.caption("Handelsplätze für " + TradingText.quantity(pieces)
                    + " Stück nach Nettoerlös zum Geldkurs"));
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
        if (!bid.getText().isBlank()) bidSource.setText("manuell erfasst; Kurs laut Quelle: " + TradingText.sourced(quoteBid));
        else if (quoteBid.available()) bidSource.setText(TradingText.provenance(quoteBid));
        compareVenues(input);
        ExitPlanModel.Product current = product;
        Sourced<BigDecimal> currentBid = quoteBid;
        java.time.Instant at = desk.environment().clock().instant();
        async.run(() -> model.preview(current, input, currentBid, at), this::showResult,
                failure -> showResult(ExitPlanModel.Result.none(Finding.Codes.NOT_AVAILABLE,
                        failure.getMessage() == null ? "Die Kostenplanung konnte nicht rechnen." : failure.getMessage())));
    }

    private void saveInput() {
        if (storeKey == null || loading) return;
        ExitPlanInput input = input();
        if (!input.hasPosition() && input.planned().isEmpty() && input.executed().isEmpty()) return;
        try {
            store.save(storeKey, input);
        } catch (RuntimeException failure) {
            // The preview still works; only the next start will not remember the inputs.
        }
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
            pending.setText("Wird berechnet …");
            return;
        }
        if (!hasPlan) {
            pending.setText(TradingText.findings(value.problems()));
            return;
        }
        SalePlan plan = value.plan().get();
        legs.getItems().setAll(plan.legs());
        realised.setText(TradingText.signed(plan.realisedGross()));
        totalGross.setText(TradingText.signed(plan.totalGross()));
        totalNet.setText(plan.totalNet().map(TradingText::signed).orElse("unbekannt, weil eine Gebühr unbekannt ist"));
        remainder.setText(remainderText(plan));
        breakEven.setText(breakEvenText(value));
        conflict.setText(conflictText(plan));
        FeeTariff used = desk.costs().tariff();
        tariff.setText(!used.verified() ? "noch nicht bestätigt, deshalb sind die Gebühren unbekannt"
                : plan.tariffVersion().isEmpty() ? "kein Tarif angewandt" : "Version " + plan.tariffVersion());
        alternatives.getChildren().clear();
        for (SalePlan.Alternative alternative : plan.alternatives()) {
            Label line = new Label(alternative.label() + ": brutto " + TradingText.signed(alternative.totalGross())
                    + ", nach Gebühren " + TradingText.signed(alternative.totalNet()));
            line.setWrapText(true);
            alternatives.getChildren().add(line);
        }
        if (!plan.alternatives().isEmpty()) alternatives.getChildren().add(0, TradingUi.caption("Alternativen"));
        List<Finding> all = new ArrayList<>(plan.findings());
        for (SaleLeg leg : plan.legs()) all.addAll(leg.findings());
        value.breakEven().ifPresent(found -> all.addAll(found.findings()));
        all.addAll(value.problems());
        TradingUi.show(findings, all);
    }

    private static String remainderText(SalePlan plan) {
        BigDecimal pieces = plan.remainingQuantity();
        if (pieces == null || pieces.signum() == 0) return "kein Rest";
        StringBuilder text = new StringBuilder(TradingText.quantity(pieces)).append(" Stück");
        text.append(" · zum Geldkurs ").append(plan.remainderAtBid().map(TradingText::money).orElse("nicht bewertbar (kein frischer Geldkurs)"));
        plan.remainderAtStress().ifPresent(value -> text.append(" · zum Stresskurs ").append(TradingText.money(value)));
        Money perCent = new Money(pieces.multiply(new BigDecimal("0.01")), plan.totalGross().currency());
        text.append(" · je Cent Kursänderung ").append(TradingText.money(perCent));
        return text.toString();
    }

    private static String breakEvenText(ExitPlanModel.Result value) {
        if (value.remainder() == null || value.remainder().signum() == 0) return "kein Rest";
        if (value.breakEven().isEmpty()) return TradingText.UNKNOWN;
        BreakEven found = value.breakEven().get();
        if (found.price().isEmpty()) return "nicht bestimmbar";
        StringBuilder text = new StringBuilder(TradingText.price(found.price().get()));
        found.surplus().ifPresent(surplus -> text.append(" · ergibt ").append(TradingText.signed(surplus)));
        found.shortfallBelow().ifPresent(shortfall -> text.append(" · ein Kursschritt darunter ").append(TradingText.signed(shortfall)));
        text.append(" · Gebühr ").append(TradingText.fee(found.fee()));
        if (!found.gridVerified()) text.append(" · Kursraster ungeprüft");
        return text.toString();
    }

    private static String conflictText(SalePlan plan) {
        List<String> parts = new ArrayList<>();
        if (!plan.splitFeasible()) {
            parts.add("Für zwei Verkäufe mit Zielvolumen fehlen " + TradingText.quantity(plan.missingQuantity())
                    + " Stück. Es wird nichts zugekauft.");
        }
        plan.targetGap().ifPresent(gap -> parts.add("Das Nettoziel wird um " + TradingText.money(gap) + " verfehlt."));
        return parts.isEmpty() ? "keiner" : String.join(" ", parts);
    }

    @Override public void close() {
        saveInput();
        closed = true;
        debounce.stop();
        async.close();
        venueAsync.close();
        quoteSubscription.close();
        accountSubscription.close();
    }

    /** One editable sale: pieces, price and, for a planned one, why it is sold. */
    private final class SaleRow {
        final TextField quantity;
        final TextField price;
        final ComboBox<OrderIntent> intent = new ComboBox<>();
        final IconButton remove = new IconButton(Icons.CLOSE, "Zeile entfernen");
        final IconButton ticket = new IconButton(Icons.TICKET, "In die Ordermaske übernehmen (es wird nichts gesendet)");
        final HBox node;

        SaleRow(boolean plannedRow, int index) {
            String prefix = plannedRow ? "exit-planned-" : "exit-executed-";
            quantity = TradingUi.field(prefix + "quantity-" + index, "Stück", 80);
            price = TradingUi.field(prefix + "price-" + index, plannedRow ? "Limit" : "Kurs", 80);
            intent.getItems().setAll(OrderIntent.PARTIAL_PROFIT, OrderIntent.PROFIT_TARGET, OrderIntent.MANUAL_EXIT,
                    OrderIntent.RISK_EXIT, OrderIntent.THESIS_EXIT, OrderIntent.TIME_EXIT);
            intent.setValue(OrderIntent.PARTIAL_PROFIT);
            intent.setCellFactory(list -> intentCell());
            intent.setButtonCell(intentCell());
            String sale = plannedRow ? "Geplanter Verkauf: " : "Ausgeführter Verkauf: ";
            quantity.setAccessibleText(sale + "Stück");
            price.setAccessibleText(sale + (plannedRow ? "Limit" : "Kurs"));
            intent.setAccessibleText(sale + "Grund");
            intent.setVisible(plannedRow);
            intent.setManaged(plannedRow);
            ticket.setId(prefix + "ticket-" + index);
            ticket.setManaged(plannedRow);
            quantity.textProperty().addListener((observable, before, after) -> changed());
            price.textProperty().addListener((observable, before, after) -> changed());
            intent.valueProperty().addListener((observable, before, after) -> changed());
            node = new HBox(6, quantity, new Label("Stück zu"), price, intent, ticket, remove);
            node.setAlignment(Pos.CENTER_LEFT);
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
