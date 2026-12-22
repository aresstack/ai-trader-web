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
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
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
    private final TextField target = TradingUi.field("entry-target", "Kurs", 90);
    private final TextField days = TradingUi.field("entry-days", "Tage", 60);
    private final TextField risk = TradingUi.field("entry-risk", "Betrag in €", 110);
    private final TextField maxStress = TradingUi.field("entry-max-stress", "Betrag in €", 110);
    private final javafx.scene.control.Button saveProfile = new javafx.scene.control.Button("Als neue Planversion festhalten");
    private final Label profileStatus = TradingUi.muted("");
    private boolean filling;
    private final PauseTransition debounce = new PauseTransition(Duration.millis(150));
    private TradePlan plan;
    private ExitPlanModel.Product product;
    private boolean closed;

    public EntrySizingView(TradingDesk desk) {
        this.desk = desk;
        this.async = new Async(desk.environment().worker());
        setSpacing(4);
        GridPane form = TradingUi.form();
        javafx.scene.layout.HBox goal = new javafx.scene.layout.HBox(6, target, new Label("in"), days, new Label("Tagen"));
        goal.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        TradingUi.row(form, "Kursziel des Basiswerts", goal);
        javafx.scene.layout.HBox limits = new javafx.scene.layout.HBox(6, risk, new Label("höchster Stressverlust"), maxStress, saveProfile);
        limits.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        TradingUi.row(form, "Risikobudget", limits);
        profileStatus.setId("entry-profile-status");
        profileStatus.setWrapText(true);
        saveProfile.setId("entry-profile-save");
        saveProfile.setOnAction(event -> saveProfile());
        for (TextField field : List.of(target, days, risk, maxStress)) {
            field.textProperty().addListener((observable, before, after) -> {
                if (!filling) profileStatus.setText(profileChanged() ? "Geändert. Der Stressverlust rechnet mit der gespeicherten Planversion." : "");
            });
        }
        TradingUi.row(form, "Budget für den Kauf", budget);
        size = TradingUi.value(form, "Größte Stückzahl", "entry-size");
        stress = TradingUi.value(form, "Stressverlust dieser Größe", "entry-stress");
        Label note = TradingUi.muted("Bedingte Rechnung zum aktuellen Briefkurs, keine Prognose. Es wird nichts vorbereitet oder gesendet.");
        note.setWrapText(true);
        getChildren().addAll(form, profileStatus, findings, note);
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
        fillProfile();
        recalculateNow();
    }

    /** Target, period and budgets of the plan; a plan without profile starts with what the thesis already says. */
    private void fillProfile() {
        filling = true;
        try {
            Optional<ValuationProfile> profile = plan == null ? Optional.empty() : plan.current().profile();
            saveProfile.setDisable(plan == null);
            if (profile.isPresent()) {
                target.setText(TradingText.input(profile.get().targetUnderlying()));
                days.setText(String.valueOf(profile.get().targetDays()));
                risk.setText(profile.get().riskBudget() == null ? "" : TradingText.input(profile.get().riskBudget().amount()));
                maxStress.setText(profile.get().maxStressLoss() == null ? "" : TradingText.input(profile.get().maxStressLoss().amount()));
                profileStatus.setText("");
            } else if (plan != null) {
                target.setText(TradingText.input(plan.current().thesis().targetPrice()));
                int holding = plan.current().thesis().maxHoldingDays();
                days.setText(holding > 0 ? String.valueOf(holding) : "");
                risk.setText("");
                maxStress.setText("");
                profileStatus.setText("Für den Stressverlust fehlen Kursziel, Zeitraum und Risikobudget. Eintragen und als Planversion festhalten.");
            } else {
                for (TextField field : List.of(target, days, risk, maxStress)) field.setText("");
                profileStatus.setText("");
            }
        } finally {
            filling = false;
        }
    }

    /** The profile as entered; empty while target, days or risk budget are missing. */
    Optional<ValuationProfile> enteredProfile() {
        Optional<BigDecimal> goal = TradingText.parse(target.getText()).filter(value -> value.signum() > 0);
        Optional<BigDecimal> horizon = TradingText.parse(days.getText()).filter(value -> value.signum() > 0);
        Optional<BigDecimal> budgetAtRisk = TradingText.parse(risk.getText()).filter(value -> value.signum() > 0);
        if (goal.isEmpty() || horizon.isEmpty() || budgetAtRisk.isEmpty()) return Optional.empty();
        Optional<ValuationProfile> before = plan == null ? Optional.empty() : plan.current().profile();
        return Optional.of(new ValuationProfile(goal.get(), horizon.get().intValue(),
                before.map(ValuationProfile::minNetProfit).orElse(Money.eur("0")), Money.eur(budgetAtRisk.get().toPlainString()),
                TradingText.parse(maxStress.getText()).filter(value -> value.signum() > 0).map(value -> Money.eur(value.toPlainString()))
                        .orElse(null),
                before.map(ValuationProfile::timeBufferDays).orElse(0),
                before.map(ValuationProfile::feeProfile).orElse(desk.costs().tariff().version()),
                before.map(ValuationProfile::allowed).orElse(java.util.EnumSet.allOf(ProductType.class))));
    }

    private boolean profileChanged() {
        Optional<ValuationProfile> before = plan == null ? Optional.empty() : plan.current().profile();
        return !enteredProfile().equals(before);
    }

    private void saveProfile() {
        if (plan == null) return;
        Optional<ValuationProfile> entered = enteredProfile();
        if (entered.isEmpty()) {
            profileStatus.setText("Es fehlt noch: Kursziel, Zeitraum in Tagen und Risikobudget.");
            return;
        }
        try {
            // The plan answers through its change listener, which shows the new version here again.
            desk.plans().revise(plan.id(), new PlanChange(null, null, null, null, null, entered.get(), null, null, null),
                    plan.current().profile().isPresent() ? "Bewertungsprofil geändert" : "Bewertungsprofil festgelegt");
        } catch (RuntimeException failure) {
            profileStatus.setText(failure.getMessage() == null ? "Das Profil konnte nicht gespeichert werden." : failure.getMessage());
        }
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
