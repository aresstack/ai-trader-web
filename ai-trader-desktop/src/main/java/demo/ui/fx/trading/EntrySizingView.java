package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanStress;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.present.AdvisorMay;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * How many pieces a fixed sum buys right now, the fee of the purchase included, and how far a warrant falls behind on
 * the way when the share dips first. A calculation at the present price, not a forecast; it prepares nothing
 * and sends nothing.
 */
public final class EntrySizingView extends VBox implements AutoCloseable {
    /**
     * What the view shows; texts only, so a test reads exactly what the user reads.
     *
     * @param pieces  whole pieces the sum buys; zero when there is none
     * @param size    what they cost, or why there are none
     * @param setback how far the position may fall behind on the way; empty for a share
     */
    record Result(BigDecimal pieces, String size, String setback, String why, List<Finding> findings) {
        static Result none(String reason) {
            return new Result(BigDecimal.ZERO, reason, "", "", List.of());
        }
    }

    private static final String EURO = "EUR", AMOUNT = "plan.amount";

    private final TradingDesk desk;
    private final WindowMemory memory;
    private final BigDecimal usual;
    private final Async async;
    private final TextField budget = TradingUi.field("entry-budget", "Betrag", 90);
    private final BigFigure pieces = new BigFigure("entry-pieces", "Stück");
    private final Button take = new Button("Übernehmen");
    private final Label size = new Label();
    private final Label setback = new Label();
    private final VBox findings = TradingUi.findings("entry-findings");
    private final PauseTransition debounce = new PauseTransition(Duration.millis(150));
    private Consumer<BigDecimal> onTake = number -> { };
    private TradePlan plan;
    private ExitPlanModel.Product product;
    private Result shown;
    private boolean closed;

    /**
     * @param usual  what one purchase usually costs, in euro; stands in the field at first, {@code null} leaves it empty
     * @param memory keeps another sum for the next time
     */
    EntrySizingView(TradingDesk desk, BigDecimal usual, WindowMemory memory) {
        super(6);
        this.desk = desk;
        this.memory = memory;
        this.usual = usual;
        this.async = new Async(desk.environment().worker());
        setId("plan-amount");
        budget.setAlignment(Pos.CENTER_RIGHT);
        budget.setMaxWidth(90);
        budget.setAccessibleText("Höchstens ausgeben, in Euro");
        budget.setTooltip(PlanPriceField.tip("So viel soll der Kauf höchstens kosten, die Gebühr eingerechnet."));
        budget.setText(memory.read(AMOUNT, BigDecimal.class).or(() -> Optional.ofNullable(usual)).map(TradingText::input).orElse(""));
        take.setId("entry-take");
        take.setMinWidth(Region.USE_PREF_SIZE);
        take.setTooltip(PlanPriceField.tip("Diese Stückzahl in den Plan übernehmen"));
        AdvisorMay.press(take).setOnAction(event -> {
            if (shown != null && shown.pieces().signum() > 0) onTake.accept(shown.pieces());
        });
        size.setId("entry-size");
        size.setWrapText(true);
        setback.setId("entry-stress");
        setback.setWrapText(true);
        for (Label label : List.of(size, setback)) {
            label.managedProperty().bind(label.visibleProperty());
            label.visibleProperty().bind(label.textProperty().isNotEmpty());
        }
        Label most = new Label("Höchstens ausgeben"), euro = new Label("€");
        for (Label label : List.of(most, euro)) {
            label.getStyleClass().add("muted");
            label.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox sum = new HBox(6, most, budget, euro);
        sum.setAlignment(Pos.CENTER_LEFT);
        FlowPane line = new FlowPane(18, 6, sum, pieces, take);
        line.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(line, size, setback, findings);
        debounce.setOnFinished(event -> {
            memory.keep(AMOUNT, amount().filter(value -> usual == null || value.compareTo(usual) != 0).orElse(null));
            recalculate();
        });
        budget.textProperty().addListener((observable, before, after) -> {
            async.invalidate();
            show(Result.none(""));
            debounce.playFromStart();
        });
    }

    /** @param handler hears the number of pieces that is to go into the plan */
    void setOnTake(Consumer<BigDecimal> handler) {
        onTake = handler;
    }

    /** The plan and its product; {@code null} clears the view. */
    public void show(TradePlan plan, ExitPlanModel.Product product) {
        this.plan = plan;
        this.product = product;
        recalculateNow();
    }

    public void recalculateNow() {
        debounce.stop();
        recalculate();
    }

    private Optional<BigDecimal> amount() {
        return TradingText.parse(budget.getText()).filter(value -> value.signum() > 0);
    }

    private void recalculate() {
        if (closed) return;
        async.invalidate();
        Optional<BigDecimal> amount = amount();
        if (plan == null || product == null || amount.isEmpty()) {
            show(Result.none(product == null ? "Für dieses Produkt ist kein Handelsplatz bekannt." : ""));
            return;
        }
        TradePlan currentPlan = plan;
        ExitPlanModel.Product current = product;
        Instant at = desk.environment().clock().instant();
        async.run(() -> calculate(desk, currentPlan, current, amount.get(), at), this::show,
                failure -> show(Result.none(failure.getMessage() == null ? "Das lässt sich gerade nicht berechnen." : failure.getMessage())));
    }

    static Result calculate(TradingDesk desk, TradePlan plan, ExitPlanModel.Product product, BigDecimal budget, Instant at) {
        Listing listing = product.listing();
        QuoteSnapshot quote = desk.data().quote(listing);
        Optional<BigDecimal> ask = quote.ask().fresh().filter(value -> value.signum() > 0);
        if (ask.isEmpty()) return Result.none("Gerade gibt es keinen Kurs, zu dem du kaufen könntest.");
        String currency = listing.currency() == null || listing.currency().isBlank() ? EURO : listing.currency();
        EntrySizing sizing = desk.costs().sizeEntry(listing, new FeeRequest("", "", DirectTrading.names(listing, product.issuer()), product.issuer(),
                product.productGroup(), OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.ONE, new Money(ask.get(), currency), at, 1),
                ask.get(), new Money(budget, EURO), BigDecimal.ONE, BigDecimal.ONE, null);
        // That a fee is estimated is said beside it; notes that change nothing stay away.
        List<Finding> notes = new ArrayList<>(sizing.findings().stream().filter(finding -> finding.severity() != Finding.Severity.INFO).toList());
        BigDecimal pieces = sizing.maxQuantity();
        if (pieces == null || pieces.signum() <= 0) {
            return new Result(BigDecimal.ZERO, Finding.contains(notes, Finding.Codes.FX_MISSING) ? "" : "Dafür gibt es kein ganzes Stück.", "", "", notes);
        }
        String price = TradingText.price(ask.get()) + " " + TradingText.symbol(currency);
        String size = "Zu " + price + " je Stück sind das " + TradingText.money(sizing.purchaseVolume())
                + sizing.purchaseFee().total().map(fee -> ", dazu " + TradingText.money(fee) + " Gebühr" + (sizing.purchaseFee().status() == FeeStatus.ESTIMATED ? ", geschätzt." : ".")).orElse(". Die Gebühr ist nicht bekannt.");

        Optional<DerivativeTerms> terms = plan.current().productTerms();
        if (terms.isEmpty()) return new Result(pieces, size, "", "", notes);
        Sourced<BigDecimal> underlying = Sourced.unavailable("", "Für den Basiswert ist kein Handelsplatz bekannt.");
        Listing underlyingListing = desk.data().listings(plan.underlyingInstrument()).stream().findFirst().orElse(null);
        if (underlyingListing != null) {
            QuoteSnapshot basis = desk.data().quote(underlyingListing);
            underlying = basis.last().available() ? basis.last() : basis.bid();
        }
        Sourced<BigDecimal> missing = Sourced.unavailable("", "Nicht geliefert.");
        Sourced<BigDecimal> fx = terms.get().needsFx()
                ? desk.data().fxRate(terms.get().settlementCurrency(), terms.get().underlyingCurrency()) : missing;
        PlanStress result = PlanStress.of(plan, desk.derivatives(),
                new ProductCandidate(terms.get(), quote, BigDecimal.ONE, BigDecimal.ONE, product.grid()),
                new MarketInputs(underlying, missing, missing, fx, at), pieces, desk.data()::fxRate);
        if (result.loss().isEmpty()) return new Result(pieces, size, "", "", notes);
        String limit = result.limit().map(most -> " Als Grenze hast du " + TradingText.money(most) + " festgelegt" + (result.withinLimit() ? "." : ", das ist mehr.")).orElse("");
        notes.addAll(result.findings().stream().filter(finding -> finding.severity() == Finding.Severity.BLOCKING).toList());
        return new Result(pieces, size, "Geht es erst abwärts, liegst du zwischendurch bis zu " + result.loss().filter(loss -> EURO.equals(loss.currency()))
                .map(loss -> TradingText.aboutEuro(loss.amount())).orElseGet(() -> TradingText.money(result.loss().get()))
                + " hinten." + limit, result.worst().map(worst -> "Gerechnet mit: " + worst.label() + ".").orElse(""), notes);
    }

    private void show(Result result) {
        shown = result;
        boolean any = result.pieces().signum() > 0;
        pieces.show(any ? TradingText.quantity(result.pieces()) : "", "So viele ganze Stücke gibt es für diese Summe, die Gebühr eingerechnet.");
        take.setDisable(!any);
        size.setText(result.size());
        setback.setText(result.setback());
        setback.setTooltip(PlanPriceField.tip(result.why()));
        TradingUi.show(findings, result.findings());
    }

    @Override public void close() {
        closed = true;
        debounce.stop();
        async.close();
    }
}
