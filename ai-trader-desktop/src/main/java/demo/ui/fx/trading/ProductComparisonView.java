package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAssessment;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.ProductComparison;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.ScenarioResult;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Real products from a finder measured against the plan: sorted by remaining term, each with
 * target result, interim loss, fees and the reason when it does not qualify. Every figure is a
 * conditional model calculation next to the observed bid and ask, never a broker price and never
 * a probability. "No match" is a result, and a product is only taken into the plan by the user.
 */
public final class ProductComparisonView extends BorderPane implements AutoCloseable {
    /** Rows of the finder that are looked up at the broker for one comparison; more would only slow it down. */
    static final int MAX_CANDIDATES = 40;

    private final DesktopContext context;
    private final TradingDesk desk;
    private final TradingWorkbench workbench;
    private final Async async;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Produktvergleich");
    private final TextField target = TradingUi.field("compare-target", "Kursziel Basiswert", 90);
    private final TextField days = TradingUi.field("compare-days", "Tage", 60);
    private final TextField minProfit = TradingUi.field("compare-min-profit", "€", 80);
    private final TextField budget = TradingUi.field("compare-budget", "€", 80);
    private final TextField stressLoss = TradingUi.field("compare-stress-loss", "€", 80);
    private final TextField timeBuffer = TradingUi.field("compare-buffer", "Tage", 60);
    private final Map<ProductType, CheckBox> kinds = new LinkedHashMap<>();
    private final Label sourceLine = new Label();
    private final Label preferred = new Label();
    private final TableView<ProductAssessment> table = new TableView<>();
    private final TableView<ScenarioResult> scenarios = new TableView<>();
    private final TextArea working = new TextArea();
    private final VBox findings = TradingUi.findings("compare-findings");
    private final Button toPlan = new Button("Dieses Produkt in den Handelsplan übernehmen");
    private final Label status = new Label();
    private final PauseTransition debounce = new PauseTransition(Duration.millis(300));

    private TradingWorkbench.Offer offer;
    private List<ProductCandidate> candidates = List.of();
    private List<String> skipped = List.of();
    private MarketInputs inputs;
    private ProductComparison comparison;
    private boolean loading;
    private boolean closed;

    public ProductComparisonView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.desk = context.trading();
        this.workbench = TradingWorkbench.of(context);
        this.async = new Async(context.worker());
        getStyleClass().add("product-comparison");
        setId("product-comparison");

        sourceLine.setId("compare-source");
        Toolbar bar = new Toolbar(sourceLine);
        bar.spacer();
        bar.getChildren().add(TradingUi.modeBadge(desk.mode()));

        GridPane profile = TradingUi.form();
        TradingUi.row(profile, "Kursziel des Basiswerts", new HBox(6, target, new Label("in"), days, new Label("Tagen")));
        TradingUi.row(profile, "Mindestens netto", new HBox(6, minProfit, new Label("Risikobudget"), budget,
                new Label("höchster Stressverlust"), stressLoss));
        TradingUi.row(profile, "Zeitpuffer nach dem Ziel", new HBox(6, timeBuffer, new Label("Tage")));
        FlowPane kindBox = new FlowPane(10, 4);
        for (ProductType type : List.of(ProductType.DISCOUNT_CALL, ProductType.CLASSIC_CALL, ProductType.CLASSIC_PUT,
                ProductType.DISCOUNT_PUT, ProductType.TURBO_LONG, ProductType.TURBO_SHORT, ProductType.OTHER_CERTIFICATE)) {
            CheckBox box = new CheckBox(type.label());
            box.setId("compare-kind-" + type.name());
            box.setSelected(type == ProductType.DISCOUNT_CALL || type == ProductType.CLASSIC_CALL);
            box.selectedProperty().addListener((observable, before, after) -> profileChanged());
            kinds.put(type, box);
            kindBox.getChildren().add(box);
        }
        TradingUi.row(profile, "Produktarten", kindBox);
        for (TextField field : List.of(target, days, minProfit, budget, stressLoss, timeBuffer)) {
            field.textProperty().addListener((observable, before, after) -> profileChanged());
        }

        buildTables();
        preferred.setId("compare-preferred");
        preferred.setWrapText(true);
        toPlan.setId("compare-to-plan");
        toPlan.setDisable(true);
        toPlan.setOnAction(action -> takeIntoPlan());
        working.setId("compare-working");
        working.setEditable(false);
        working.setWrapText(true);
        working.setPrefRowCount(8);
        VBox top = new VBox(6, bar, TradingUi.section("Was das Produkt leisten soll", profile), preferred, findings);
        top.setPadding(new Insets(0, 8, 4, 8));
        VBox lower = new VBox(6, TradingUi.caption("Szenarien des gewählten Produkts (bedingte Rechnungen, keine Prognose)"), scenarios,
                TradingUi.caption("Rechenweg"), working, toPlan);
        lower.setPadding(new Insets(8));
        SplitPane split = new SplitPane(table, TradingUi.scroll(lower));
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.55);
        setTop(top);
        setCenter(split);
        status.getStyleClass().add("panel-status");
        status.setId("compare-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.setWrapText(true);
        setBottom(status);
        debounce.setOnFinished(event -> compare());

        workbench.offerProperty().addListener((observable, before, after) -> {
            if (!closed) showOffer(after);
        });
        workbench.activePlanProperty().addListener((observable, before, after) -> {
            if (!closed) presetFromPlan();
        });
        presetFromPlan();
        showOffer(workbench.offerProperty().get());
    }

    private void buildTables() {
        table.setId("compare-table");
        table.setAccessibleText("Produkte im Vergleich");
        TradingUi.number(table, "Laufzeitgruppe", 100, row -> row.maturityBucket() + " Tage");
        TradingUi.column(table, "Produkt", 190, row -> row.candidate().terms().product().label());
        TradingUi.column(table, "Art", 100, row -> row.candidate().terms().type() == null ? TradingText.UNKNOWN : row.candidate().terms().type().label());
        TradingUi.column(table, "Fällig", 120, row -> TradingText.date(row.candidate().terms().valuationDate())
                + " (" + (row.daysFromTarget() >= 0 ? "+" : "") + row.daysFromTarget() + " T. zum Ziel)");
        TradingUi.number(table, "Basispreis", 80, row -> TradingText.price(row.candidate().terms().strike()));
        TradingUi.number(table, "Cap", 80, row -> TradingText.price(row.candidate().terms().cap()));
        TradingUi.number(table, "Abstand", 70, row -> row.strikeDistancePercent().map(TradingText::percent).orElse(TradingText.MISSING));
        TradingUi.number(table, "Omega", 60, row -> row.valuation().omega().map(value -> TradingText.number(value, 1)).orElse(TradingText.MISSING));
        TradingUi.number(table, "Spanne", 70, row -> row.spread().map(value -> TradingText.price(value) + " €").orElse(TradingText.MISSING));
        Confidential.stake(TradingUi.number(table, "Stück", 70, row -> row.chosenQuantity().map(TradingText::quantity).orElse(TradingText.MISSING)));
        Confidential.stake(TradingUi.number(table, "Einsatz", 90, row -> row.stake().map(TradingText::money).orElse(TradingText.MISSING)));
        TradingUi.number(table, "Zielergebnis", 100, row -> row.targetResult().map(TradingText::signed).orElse(TradingText.UNKNOWN));
        TradingUi.number(table, "Zwischenverlust", 100, row -> row.interimLoss().map(TradingText::money).orElse(TradingText.UNKNOWN));
        TradingUi.number(table, "Schlechtester Fall", 110, row -> row.worstScenarioLoss().map(TradingText::money).orElse(TradingText.UNKNOWN));
        TradingUi.column(table, "Gebühren", 150, row -> row.fees().isEmpty() ? TradingText.UNKNOWN
                : row.fees().stream().map(TradingText::fee).collect(Collectors.joining(" + ")));
        TradingUi.column(table, "Modellgüte", 110, row -> row.valuation().calibration().label());
        TradingUi.column(table, "Datenstand", 170, row -> TradingText.provenance(row.candidate().quote().bid()));
        TradingUi.column(table, "Nur Laufzeit verschieden", 130, row -> row.comparable() ? "ja" : "nein, kein reiner Laufzeiteffekt");
        TradingUi.column(table, "Urteil", 320, row -> row.qualifies() ? "kommt in Frage" : "abgelehnt: " + TradingText.findings(row.rejections()).replace('\n', ' '));
        table.setPlaceholder(TradingUi.placeholder("Noch keine Produkte zum Vergleichen. In der Suche nach Optionsscheinen oder Zertifikaten"
                + " suchen und dort mit der rechten Maustaste „Mit Handelsplan vergleichen“ wählen."));
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> showDetail(after));
        table.setContextMenu(new ContextMenu(ExportActions.table(table, () -> "Produktvergleich").toArray(new javafx.scene.control.MenuItem[0])));

        scenarios.setId("compare-scenarios");
        TradingUi.column(scenarios, "Szenario", 220, row -> row.scenario().label());
        TradingUi.column(scenarios, "Pfad", 220, row -> row.scenario().path().stream()
                .map(point -> "Tag " + point.day() + ": " + TradingText.percent(point.changePercent())).collect(Collectors.joining(", ")));
        TradingUi.number(scenarios, "Wert am Tief", 100, row -> TradingText.money(row.valueAtLow()));
        TradingUi.number(scenarios, "Zwischenverlust", 100, row -> TradingText.money(row.interimLoss()));
        TradingUi.number(scenarios, "Erholt an Tag", 90, row -> row.recoveryDay().map(String::valueOf).orElse("nie"));
        TradingUi.number(scenarios, "Ohne Erholung", 100, row -> TradingText.signed(row.lossWithoutRecovery()));
        TradingUi.number(scenarios, "Bei Zieleintritt", 100, row -> TradingText.signed(row.resultAtTarget()));
        TradingUi.column(scenarios, "Vorzeitig beendet", 110, row -> row.terminated() ? "ja (Barriere)" : "nein");
        scenarios.setPlaceholder(new Label("Ein Produkt in der Tabelle wählen."));
        scenarios.setPrefHeight(150);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** The newest comparison; {@code null} while none was calculated. */
    public ProductComparison comparison() {
        return comparison;
    }

    /** Target and deadline of the plan in work fill the profile, as long as the user typed nothing else. */
    private void presetFromPlan() {
        PlanId active = workbench.activePlanProperty().get();
        Optional<TradePlan> plan = active == null ? Optional.empty() : desk.plans().plan(active);
        title.set(plan.map(found -> "Produktvergleich · " + found.underlyingInstrument().label()).orElse("Produktvergleich"));
        if (plan.isEmpty()) return;
        loading = true;
        try {
            Optional<ValuationProfile> stored = plan.get().current().profile();
            Thesis thesis = plan.get().current().thesis();
            LocalDate today = LocalDate.ofInstant(desk.environment().clock().instant(), ZoneId.systemDefault());
            if (stored.isPresent()) {
                ValuationProfile profile = stored.get();
                target.setText(TradingText.input(profile.targetUnderlying()));
                days.setText(String.valueOf(profile.targetDays()));
                minProfit.setText(profile.minNetProfit() == null ? "" : TradingText.input(profile.minNetProfit().amount()));
                budget.setText(profile.riskBudget() == null ? "" : TradingText.input(profile.riskBudget().amount()));
                stressLoss.setText(profile.maxStressLoss() == null ? "" : TradingText.input(profile.maxStressLoss().amount()));
                timeBuffer.setText(String.valueOf(profile.timeBufferDays()));
                kinds.forEach((type, box) -> box.setSelected(profile.allowed().contains(type)));
            } else {
                if (target.getText().isBlank() && thesis.targetPrice() != null) target.setText(TradingText.input(thesis.targetPrice()));
                if (days.getText().isBlank() && thesis.deadline() != null) {
                    days.setText(String.valueOf(Math.max(1, ChronoUnit.DAYS.between(today, thesis.deadline()))));
                }
            }
        } finally {
            loading = false;
        }
        profileChanged();
    }

    private void showOffer(TradingWorkbench.Offer shown) {
        offer = shown;
        candidates = List.of();
        comparison = null;
        table.getItems().clear();
        showDetail(null);
        if (shown == null) {
            sourceLine.setText("Noch keine Produkte übergeben");
            return;
        }
        sourceLine.setText(shown.hits().size() + " Produkte aus der Suche, eingefroren am " + TradingText.stamp(shown.frozenAt())
                + (shown.underlying() == null ? "" : " · Basiswert " + shown.underlying().name()));
        status.setText("Kurse und Stammdaten der Produkte werden gelesen …");
        Instant now = desk.environment().clock().instant();
        async.run(() -> freeze(shown, now), frozen -> {
            candidates = frozen.candidates();
            skipped = frozen.skipped();
            inputs = frozen.inputs();
            compare();
        }, failure -> status.setText(failure.getMessage() == null ? "Die Produkte konnten nicht gelesen werden." : failure.getMessage()));
    }

    private record Frozen(List<ProductCandidate> candidates, List<String> skipped, MarketInputs inputs) {
    }

    /** Read terms and quotes of the offered rows once; products that cannot be identified are listed, not guessed. */
    private Frozen freeze(TradingWorkbench.Offer shown, Instant now) {
        List<ProductCandidate> found = new ArrayList<>();
        List<String> left = new ArrayList<>();
        String fxNeeded = null;
        String settlement = null;
        for (DerivativeHit hit : shown.hits().stream().limit(MAX_CANDIDATES).toList()) {
            // A finder row does not name its underlying; the search does. The valuation needs it for dividends.
            Optional<DerivativeTerms> terms = desk.derivatives().terms(shown.kind(), hit)
                    .map(read -> com.aresstack.aitrader.application.trading.derivative.UnderlyingLink.attach(read, shown.underlying()));
            if (terms.isEmpty()) {
                left.add(hit.name() + ": Produktart nicht erkannt");
                continue;
            }
            InstrumentRef reference = new InstrumentRef("", hit.wkn(), hit.isin(), hit.name());
            Listing listing = desk.data().listings(reference).stream().findFirst().orElse(null);
            if (listing == null) {
                left.add(hit.name() + ": beim Broker kein Handelsplatz gefunden");
                continue;
            }
            QuoteSnapshot quote = desk.data().quote(listing);
            found.add(new ProductCandidate(terms.get(), quote, BigDecimal.ONE, BigDecimal.ONE, desk.data().priceGrid(listing)));
            if (terms.get().needsFx()) {
                fxNeeded = terms.get().underlyingCurrency();
                settlement = terms.get().settlementCurrency();
            }
        }
        if (shown.hits().size() > MAX_CANDIDATES) {
            left.add((shown.hits().size() - MAX_CANDIDATES) + " weitere Zeilen nicht verglichen (höchstens " + MAX_CANDIDATES + " je Vergleich)");
        }
        Sourced<BigDecimal> underlyingPrice = Sourced.unavailable("", "Kein Basiswert übergeben.");
        if (shown.underlying() != null) {
            Listing listing = desk.data().listings(InstrumentRef.of(shown.underlying())).stream().findFirst().orElse(null);
            if (listing != null) {
                QuoteSnapshot quote = desk.data().quote(listing);
                underlyingPrice = quote.last().available() ? quote.last() : quote.bid();
            } else {
                underlyingPrice = Sourced.unavailable("", "Für den Basiswert ist kein Handelsplatz bekannt.");
            }
        }
        Sourced<BigDecimal> fx = fxNeeded == null ? Sourced.unavailable("", "Nicht benötigt.") : desk.data().fxRate(settlement, fxNeeded);
        Sourced<BigDecimal> missing = Sourced.unavailable("", "Nicht geliefert.");
        return new Frozen(found, left, new MarketInputs(underlyingPrice, missing, missing, fx, now));
    }

    private void profileChanged() {
        if (loading) return;
        debounce.playFromStart();
    }

    /** The profile as entered; empty while target, days or budget are missing. */
    Optional<ValuationProfile> profile() {
        Optional<BigDecimal> goal = TradingText.parse(target.getText());
        Optional<BigDecimal> horizon = TradingText.parse(days.getText());
        Optional<BigDecimal> risk = TradingText.parse(budget.getText());
        if (goal.isEmpty() || horizon.isEmpty() || risk.isEmpty()) return Optional.empty();
        Set<ProductType> allowed = EnumSet.noneOf(ProductType.class);
        kinds.forEach((type, box) -> {
            if (box.isSelected()) allowed.add(type);
        });
        return Optional.of(new ValuationProfile(goal.get(), horizon.get().intValue(),
                Money.eur(TradingText.parse(minProfit.getText()).orElse(BigDecimal.ZERO).toPlainString()),
                Money.eur(risk.get().toPlainString()),
                TradingText.parse(stressLoss.getText()).map(value -> Money.eur(value.toPlainString())).orElse(null),
                TradingText.parse(timeBuffer.getText()).map(BigDecimal::intValue).orElse(0), desk.costs().tariff().version(), allowed));
    }

    /** Compare now instead of after the typing pause, e.g. in a test. */
    public void compareNow() {
        debounce.stop();
        compare();
    }

    private void compare() {
        if (closed || offer == null) return;
        Optional<ValuationProfile> profile = profile();
        if (profile.isEmpty()) {
            status.setText("Kursziel, Tage bis zum Ziel und Risikobudget angeben, dann wird verglichen.");
            return;
        }
        if (inputs == null) return;
        List<ProductCandidate> frozen = candidates;
        MarketInputs market = inputs;
        comparison = null;
        table.getItems().clear();
        status.setText("Wird verglichen …");
        async.run(() -> desk.derivatives().compare(profile.get(), frozen, market), this::show,
                failure -> status.setText(failure.getMessage() == null ? "Der Vergleich ist fehlgeschlagen." : failure.getMessage()));
    }

    private void show(ProductComparison result) {
        comparison = result;
        List<ProductAssessment> rows = result.assessments() == null ? List.of() : result.assessments();
        table.getItems().setAll(rows);
        List<Finding> all = new ArrayList<>(result.findings() == null ? List.of() : result.findings());
        TradingUi.show(findings, all);
        Optional<ProductAssessment> best = result.preferred() == null ? Optional.empty() : result.preferred();
        preferred.setText(best.map(row -> "Bevorzugt: " + row.candidate().terms().product().label()
                + " (bei ähnlicher Zielerreichung der kleinere Verlust im schlechtesten Fall)")
                .orElse(rows.isEmpty() ? "" : "Kein Treffer: keines der Produkte erfüllt die Vorgaben. Die Gründe stehen je Zeile."));
        best.ifPresent(row -> table.getSelectionModel().select(row));
        status.setText(rows.size() + " Produkte verglichen · Modellversion " + (result.modelVersion().isEmpty() ? "–" : result.modelVersion())
                + " · Basiswert " + TradingText.sourced(result.inputs().underlyingPrice())
                + (skipped.isEmpty() ? "" : " · nicht verglichen: " + String.join("; ", skipped)));
    }

    private void showDetail(ProductAssessment row) {
        toPlan.setDisable(row == null);
        if (row == null) {
            scenarios.getItems().clear();
            working.clear();
            return;
        }
        scenarios.getItems().setAll(row.scenarios() == null ? List.of() : row.scenarios());
        working.setText(workingText(row));
    }

    /** The calculation of one product in words: observed prices, model figures, quantities, fees and hints. */
    static String workingText(ProductAssessment row) {
        DerivativeTerms terms = row.candidate().terms();
        QuoteSnapshot quote = row.candidate().quote();
        Valuation valuation = row.valuation();
        StringBuilder text = new StringBuilder();
        text.append("Beobachtet: Geld ").append(TradingText.sourced(quote.bid())).append(", Brief ").append(TradingText.sourced(quote.ask())).append('\n');
        text.append("Bedingungen: ").append(terms.type() == null ? TradingText.UNKNOWN : terms.type().label())
                .append(", Basispreis ").append(TradingText.price(terms.strike())).append(", Cap ").append(TradingText.price(terms.cap()))
                .append(", Barriere ").append(TradingText.price(terms.barrier())).append(", Bezugsverhältnis ").append(TradingText.price(terms.ratio()))
                .append(", Bewertungstag ").append(TradingText.date(terms.valuationDate())).append('\n');
        if (terms.unverified() != null && !terms.unverified().isEmpty()) {
            text.append("Nicht bestätigt: ").append(String.join(", ", terms.unverified())).append('\n');
        }
        text.append("Modell ").append(valuation.modelId().isEmpty() ? "–" : valuation.modelId()).append(" (").append(valuation.calibration().label())
                .append("): Modellwert ").append(valuation.modelValue().map(TradingText::price).orElse(TradingText.UNKNOWN))
                .append(", innerer Wert ").append(valuation.intrinsic().map(TradingText::price).orElse(TradingText.UNKNOWN))
                .append(", höchste Auszahlung ").append(valuation.maxPayout().map(TradingText::price).orElse(TradingText.UNKNOWN))
                .append(", Gewinnschwelle des Basiswerts ").append(valuation.breakEvenUnderlying().map(TradingText::price).orElse(TradingText.UNKNOWN))
                .append(", Abweichung zur Kursmitte ").append(valuation.deviationFromMid().map(TradingText::price).orElse(TradingText.UNKNOWN))
                .append(". Der Modellwert ist kein Brokerkurs.\n");
        text.append("Menge: kleinste Zielmenge ").append(row.minTargetQuantity().map(TradingText::quantity).orElse(TradingText.UNKNOWN))
                .append(", größte verträgliche Menge ").append(row.maxQuantity().map(TradingText::quantity).orElse(TradingText.UNKNOWN))
                .append(", gerechnet mit ").append(row.chosenQuantity().map(TradingText::quantity).orElse(TradingText.UNKNOWN)).append(" Stück, Einsatz ")
                .append(row.stake().map(TradingText::money).orElse(TradingText.UNKNOWN)).append('\n');
        text.append("Gebühren: ");
        if (row.fees().isEmpty()) text.append(TradingText.UNKNOWN);
        for (FeeQuote fee : row.fees()) text.append(TradingText.fee(fee)).append(fee.tariffVersion().isEmpty() ? "" : " nach der Preisliste " + fee.tariffVersion()).append("; ");
        text.append('\n');
        List<Finding> notes = new ArrayList<>(row.rejections());
        notes.addAll(row.hints());
        notes.addAll(valuation.findings());
        String lines = TradingText.findings(notes);
        if (!lines.isEmpty()) text.append(lines).append('\n');
        return text.toString();
    }

    /** Store product, frozen terms and profile as a new plan version. */
    private void takeIntoPlan() {
        ProductAssessment row = table.getSelectionModel().getSelectedItem();
        PlanId active = workbench.activePlanProperty().get();
        if (row == null) return;
        if (active == null || desk.plans().plan(active).isEmpty()) {
            status.setText("Kein Handelsplan in Arbeit. Erst im Fenster „Handelsplan“ einen Plan anlegen oder wählen.");
            return;
        }
        try {
            DerivativeTerms terms = row.candidate().terms();
            desk.plans().revise(active, PlanChange.product(terms.product(), terms, profile().orElse(null)),
                    "Produkt gewählt: " + terms.product().label() + (row.qualifies() ? "" : " (trotz Ablehnung im Vergleich)"));
            status.setText(terms.product().label() + " steht jetzt im Handelsplan. Die Bedingungen sind mit Stand "
                    + TradingText.stamp(terms.collectedAt()) + " eingefroren.");
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Das Produkt konnte nicht übernommen werden." : failure.getMessage());
        }
    }

    @Override public void close() {
        closed = true;
        debounce.stop();
        async.close();
    }
}
