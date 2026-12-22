package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanStress;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import javafx.animation.PauseTransition;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Sizing a new position: how many pieces a budget buys at the ask after the purchase fee, and
 * the largest loss of that size over the plan's standard scenarios against its risk budget.
 * A conditional calculation, not a forecast; it prepares nothing and sends nothing.
 */
public final class EntrySizingView extends VBox implements AutoCloseable {
    /** What the view shows; texts only, so a test reads exactly what the user reads. */
    record Result(String size, String stress, List<Finding> findings) {
    }

    private final TradingDesk desk;
    private final Async async;
    private final TextField budget = TradingUi.field("entry-budget", "Betrag in €", 110);
    private final Label size;
    private final Label stress;
    private final VBox findings = TradingUi.findings("entry-findings");
    private final PauseTransition debounce = new PauseTransition(Duration.millis(150));
    private TradePlan plan;
    private ExitPlanModel.Product product;
    private boolean closed;

    public EntrySizingView(TradingDesk desk) {
        this.desk = desk;
        this.async = new Async(desk.environment().worker());
        setSpacing(4);
        GridPane form = TradingUi.form();
        TradingUi.row(form, "Budget für den Kauf", budget);
        size = TradingUi.value(form, "Größte Stückzahl", "entry-size");
        stress = TradingUi.value(form, "Stressverlust dieser Größe", "entry-stress");
        Label note = TradingUi.muted("Bedingte Rechnung zum aktuellen Briefkurs, keine Prognose. Es wird nichts vorbereitet oder gesendet.");
        note.setWrapText(true);
        getChildren().addAll(form, findings, note);
        debounce.setOnFinished(event -> recalculate());
        budget.textProperty().addListener((observable, before, after) -> {
            async.invalidate();
            show(new Result(TradingText.MISSING, TradingText.MISSING, List.of()));
            debounce.playFromStart();
        });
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

    private void recalculate() {
        if (closed) return;
        async.invalidate();
        Optional<BigDecimal> amount = TradingText.parse(budget.getText()).filter(value -> value.signum() > 0);
        if (plan == null || product == null || amount.isEmpty()) {
            show(new Result(plan == null || product == null ? "erst Plan und Produkt wählen" : "Budget eintragen", TradingText.MISSING, List.of()));
            return;
        }
        TradePlan currentPlan = plan;
        ExitPlanModel.Product current = product;
        Instant at = desk.environment().clock().instant();
        async.run(() -> calculate(desk, currentPlan, current, amount.get(), at), this::show,
                failure -> show(new Result(failure.getMessage() == null ? "nicht berechenbar" : failure.getMessage(),
                        TradingText.UNKNOWN, List.of())));
    }

    static Result calculate(TradingDesk desk, TradePlan plan, ExitPlanModel.Product product, BigDecimal budget, Instant at) {
        Listing listing = product.listing();
        String currency = listing.currency() == null || listing.currency().isBlank() ? "EUR" : listing.currency();
        QuoteSnapshot quote = desk.data().quote(listing);
        Optional<BigDecimal> ask = quote.ask().fresh().filter(value -> value.signum() > 0);
        if (ask.isEmpty()) {
            return new Result("kein frischer Briefkurs, deshalb keine Stückzahl", TradingText.UNKNOWN, List.of());
        }
        List<Finding> notes = new ArrayList<>();
        EntrySizing sizing = desk.costs().sizeEntry(listing, new FeeRequest("", "", listing.exchangeId(), product.issuer(),
                product.productGroup(), OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.ONE, new Money(ask.get(), currency), at, 1),
                ask.get(), new Money(budget, currency), BigDecimal.ONE, BigDecimal.ONE, null);
        notes.addAll(sizing.findings());
        BigDecimal pieces = sizing.maxQuantity();
        String size = pieces == null || pieces.signum() <= 0 ? "keine: das Budget reicht nicht für ein Stück samt Gebühr"
                : TradingText.quantity(pieces) + " Stück zum Brief " + TradingText.price(ask.get()) + " = "
                + TradingText.money(sizing.purchaseVolume()) + ", Kaufgebühr " + TradingText.fee(sizing.purchaseFee());
        if (pieces == null || pieces.signum() <= 0) return new Result(size, TradingText.MISSING, notes);

        Optional<DerivativeTerms> terms = plan.current().productTerms();
        if (terms.isEmpty()) {
            return new Result(size, "unbekannt: zum Produkt sind keine Produktdaten gespeichert", notes);
        }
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
                new MarketInputs(underlying, missing, missing, fx, at), pieces);
        notes.addAll(result.findings());
        String stress;
        if (result.loss().isEmpty()) {
            stress = TradingText.UNKNOWN + " (nicht null)";
        } else {
            stress = TradingText.money(result.loss().get()) + result.worst().map(worst -> " im Szenario „" + worst.label() + "“").orElse("");
            stress += result.limit().map(limit -> " · " + result.limitOrigin() + " " + TradingText.money(limit) + ": "
                    + (result.withinLimit() ? "eingehalten" : "überschritten")).orElse(" · im Plan ist keine Verlustgrenze genannt");
        }
        return new Result(size, stress, notes);
    }

    private void show(Result result) {
        size.setText(result.size());
        stress.setText(result.stress());
        TradingUi.show(findings, result.findings());
    }

    @Override public void close() {
        closed = true;
        debounce.stop();
        async.close();
    }
}
