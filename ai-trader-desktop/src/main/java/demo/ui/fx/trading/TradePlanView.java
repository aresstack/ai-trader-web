package demo.ui.fx.trading;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.ui.ValueChip;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The versioned trade plan of one underlying: the thesis written down before the chart confirms
 * anything, the chosen product and the exit preview. A new window takes over the instrument in
 * focus and shows its plan, or an empty thesis for it. Saving appends a version with its reason;
 * earlier versions stay readable and are never overwritten.
 */
public final class TradePlanView extends BorderPane implements AutoCloseable {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final TradingDesk desk;
    private final TradingWorkbench workbench;
    private final Async async;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Handelsplan");
    private final Subscription planChanges;

    private final ValueChip planChip = new ValueChip("Plan wählen oder neuen Plan beginnen");
    private final ValueChip versionChip = new ValueChip("Frühere Versionen ansehen");
    private final ValueChip stateChip = new ValueChip("Stand der These ändern");
    private final Label status = new Label();

    private final TextArea event = area("plan-event", "Was ist passiert?");
    private final TextField source = TradingUi.field("plan-source", "Quelle, z. B. Meldung oder Link", 260);
    private final TextField published = TradingUi.field("plan-published", "TT.MM.JJJJ", 110);
    private final ComboBox<Direction> direction = new ComboBox<>();
    private final TextField move = TradingUi.field("plan-move", "%", 70);
    private final TextField targetPrice = TradingUi.field("plan-target", "Kursziel", 90);
    private final TextField deadline = TradingUi.field("plan-deadline", "TT.MM.JJJJ", 110);
    private final TextField holdingDays = TradingUi.field("plan-holding-days", "Handelstage", 70);
    private final TextField regime = TradingUi.field("plan-regime", "z. B. Seitwärts", 180);
    private final TextArea overreaction = area("plan-overreaction", "Weshalb könnte die Reaktion überzogen sein?");
    private final TextArea assumption = area("plan-assumption", "Welche fundamentale Annahme bleibt bestehen?");
    private final TextArea invalidation = area("plan-invalidation", "Was würde die These entkräften?");
    private final TextArea counter = area("plan-counter", "Gegenargumente, eines je Zeile");
    private final TextField deviation = TradingUi.field("plan-deviation", "Wo widerspricht der Chart der These?", 320);
    private final TextField reason = TradingUi.field("plan-reason", "Grund der Änderung", 320);
    private final Button save = new Button("Plan anlegen");
    private final Label versionNote = TradingUi.muted("");
    private final Label productLine = new Label();
    private final ValueChip venueChip = new ValueChip("Handelsplatz für die Vorschau");
    private final ExitPlanView exit;
    private final EntrySizingView entry;
    private final PlanObservationsView observations;
    private PlanObservation.Candidate trigger;
    private final VBox form = new VBox(10);

    private Instrument instrument;
    private Listing instrumentListing;
    private TradePlan plan;
    private int shownVersion;
    private List<Listing> productListings = List.of();
    private Listing productListing;
    private boolean closed;

    public TradePlanView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        this.desk = context.trading();
        this.workbench = TradingWorkbench.of(context);
        this.async = new Async(context.worker());
        this.exit = new ExitPlanView(desk, workbench.exitPlans());
        this.entry = new EntrySizingView(desk);
        this.observations = new PlanObservationsView(workbench.observations(), context.research(), desk.environment().clock(),
                context.worker(), desk.data()::instrument);
        getStyleClass().add("trade-plan");
        setId("trade-plan");

        planChip.setId("plan-chip");
        planChip.setMenuSide(javafx.geometry.Side.BOTTOM);
        planChip.setItems(this::planMenu);
        versionChip.setId("plan-version-chip");
        versionChip.setMenuSide(javafx.geometry.Side.BOTTOM);
        versionChip.setItems(this::versionMenu);
        stateChip.setId("plan-state-chip");
        stateChip.setMenuSide(javafx.geometry.Side.BOTTOM);
        stateChip.setItems(this::stateMenu);
        Toolbar bar = new Toolbar(planChip, versionChip, stateChip);
        bar.spacer();
        bar.getChildren().add(TradingUi.modeBadge(desk.mode()));
        setTop(bar);

        direction.getItems().setAll(Direction.LONG, Direction.SHORT);
        direction.setValue(Direction.LONG);
        direction.setId("plan-direction");
        GridPane thesis = TradingUi.form();
        TradingUi.row(thesis, "Ereignis", event);
        TradingUi.row(thesis, "Quelle", source);
        TradingUi.row(thesis, "Veröffentlicht am", published);
        TradingUi.row(thesis, "Richtung", direction);
        TradingUi.row(thesis, "Erwartete Bewegung", new HBox(6, move, new Label("%, Kursziel"), targetPrice));
        TradingUi.row(thesis, "Frist bis", new HBox(6, deadline, new Label("höchstens"), holdingDays, new Label("Handelstage halten")));
        TradingUi.row(thesis, "Marktumfeld", regime);
        TradingUi.row(thesis, "Reaktion überzogen, weil", overreaction);
        TradingUi.row(thesis, "Bleibt bestehen", assumption);
        TradingUi.row(thesis, "Widerlegt, wenn", invalidation);
        TradingUi.row(thesis, "Gegenargumente", counter);
        TradingUi.row(thesis, "Abweichung im Chart", deviation);
        TradingUi.row(thesis, "Grund der Änderung", reason);
        save.setId("plan-save");
        save.setOnAction(action -> save());
        versionNote.setId("plan-version-note");

        productLine.setId("plan-product");
        productLine.setWrapText(true);
        venueChip.setId("plan-venue-chip");
        venueChip.setItems(this::venueMenu);
        Label productHint = TradingUi.muted("Produkt aus einem Finder oder dem Produktvergleich übernehmen, oder ein Instrument hierher ziehen.");
        VBox product = TradingUi.section("Produkt", new HBox(8, productLine, venueChip), productHint);
        InstrumentDrag.target(product, transfer -> {
            if (transfer.resolved()) chooseProduct(InstrumentRef.of(transfer.instrument()), null);
            else chooseProduct(InstrumentRef.ofWkn(transfer.instrumentId(), transfer.label()), null);
        });
        exit.setOnTicket(this::prepareSale);

        form.getChildren().addAll(TradingUi.section("These", thesis, new HBox(8, save, versionNote)),
                TradingUi.section("Herangezogene Beobachtungen", observations), product,
                TradingUi.section("Einstieg dimensionieren", entry),
                TradingUi.section("Ausstieg, Gebühren und Restbestand", exit));
        form.setPadding(new Insets(8));
        setCenter(TradingUi.scroll(form));
        status.getStyleClass().add("panel-status");
        status.setId("plan-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.setWrapText(true);
        setBottom(status);
        InstrumentDrag.target(bar, transfer -> {
            if (transfer.resolved()) showInstrument(transfer.instrument(), transfer.listing());
        });

        planChanges = desk.plans().onChange(changed -> Async.onFx(() -> {
            if (!closed && plan != null && plan.id().equals(changed.id())) showPlan(changed, changed.current().number());
        }));
        workbench.activePlanProperty().addListener((observable, before, after) -> {
            if (!closed && after != null && (plan == null || !plan.id().equals(after))) {
                desk.plans().plan(after).ifPresent(found -> showPlan(found, found.current().number()));
            }
        });
        workbench.planRequestProperty().addListener((observable, before, after) -> {
            if (!closed && after != null) take(after);
        });
        PlanId active = workbench.activePlanProperty().get();
        Optional<TradePlan> activePlan = active == null ? Optional.empty() : desk.plans().plan(active);
        if (workbench.planRequestProperty().get() != null) {
            take(workbench.planRequestProperty().get());
        } else if (activePlan.isPresent()) {
            showPlan(activePlan.get(), activePlan.get().current().number());
        } else {
            Selection focus = workspace == null ? null : workspace.focusSelection().orElse(null);
            showInstrument(focus == null ? null : focus.instrument(), focus == null ? null : focus.listing());
        }
    }

    private static TextArea area(String id, String prompt) {
        TextArea area = new TextArea();
        area.setId(id);
        area.setPromptText(prompt);
        area.setPrefRowCount(2);
        area.setWrapText(true);
        return area;
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** The plan on screen; empty while the thesis of a new plan is still being written. */
    public Optional<TradePlan> plan() {
        return Optional.ofNullable(plan);
    }

    public ExitPlanView exitPlan() {
        return exit;
    }

    public PlanObservationsView observations() {
        return observations;
    }

    /**
     * Show the newest plan of an instrument, or an empty thesis for it. Without an instrument the
     * newest plan of all is shown, so the window is never empty when there is something to see.
     */
    public void showInstrument(Instrument selected, Listing listing) {
        instrument = selected;
        instrumentListing = listing;
        List<TradePlan> plans = desk.plans().plans();
        Optional<TradePlan> match = selected == null ? plans.stream().findFirst()
                : plans.stream().filter(candidate -> candidate.underlyingInstrument().sameInstrument(InstrumentRef.of(selected))).findFirst();
        if (match.isPresent()) showPlan(match.get(), match.get().current().number());
        else showDraft();
    }

    /** Another window asked for a thesis on an instrument; a triggering message prefills a new draft only. */
    private void take(TradingWorkbench.PlanRequest request) {
        workbench.planRequestProperty().set(null);
        showInstrument(request.instrument(), request.listing());
        if (plan == null && !request.event().isBlank()) {
            event.setText(request.event());
            source.setText(request.source());
            published.setText(request.published() == null ? ""
                    : TradingText.date(request.published().atZone(java.time.ZoneId.systemDefault()).toLocalDate()));
            trigger = new PlanObservation.Candidate(PlanObservation.Kind.NEWS,
                    "news:" + Integer.toHexString((request.event() + "|" + request.published()).hashCode()), request.event(),
                    request.source(), request.published(), "", "");
        }
    }

    private void showDraft() {
        // A message belongs to the draft it started; a new draft begins without one.
        trigger = null;
        plan = null;
        shownVersion = 0;
        workbench.activePlanProperty().set(null);
        fill(null, "");
        setEditable(true);
        save.setText("Plan anlegen");
        save.setDisable(instrument == null);
        reason.setDisable(true);
        deviation.setDisable(true);
        versionNote.setText("");
        planChip.setValue(instrument == null ? "Kein Instrument" : "Neuer Plan · " + instrument.name());
        versionChip.setValue("neu");
        stateChip.setValue(TradingText.MISSING);
        stateChip.setDisable(true);
        versionChip.setDisable(true);
        title.set(instrument == null ? "Handelsplan" : "Handelsplan · " + instrument.name());
        productLine.setText("Noch kein Plan. Erst die These festhalten, dann das Produkt wählen.");
        venueChip.setVisible(false);
        exit.show(null, null, "");
        entry.show(null, null);
        observations.show(null, null, false);
        status.setText(instrument == null
                ? "Kein Instrument im Fokus. Ein Instrument im Chart oder in der Watchlist wählen oder hierher ziehen."
                : "Neue These für " + instrument.name() + ". Eine negative Nachricht allein ist kein Kaufsignal: bitte begründen.");
    }

    private void showPlan(TradePlan shown, int number) {
        trigger = null;
        plan = shown;
        shownVersion = number;
        if (!Objects.equals(workbench.activePlanProperty().get(), shown.id())) workbench.activePlanProperty().set(shown.id());
        PlanVersion version = shown.version(number).orElse(shown.current());
        boolean current = version.number() == shown.current().number();
        fill(version.thesis(), version.chartDeviation());
        setEditable(current);
        save.setText("Neue Version speichern");
        save.setDisable(!current);
        reason.setDisable(!current);
        deviation.setDisable(!current);
        reason.clear();
        planChip.setValue(shown.underlyingInstrument().label());
        versionChip.setValue("Version " + version.number() + " von " + shown.versions().size());
        versionChip.setDisable(false);
        stateChip.setValue("These " + version.state().label());
        stateChip.setDisable(!current);
        versionNote.setText((current ? "Aktuelle Version " : "Frühere Version, nur lesbar: ") + version.number() + " vom "
                + TradingText.stamp(version.createdAt()) + (version.reason().isEmpty() ? "" : " · " + version.reason()));
        title.set("Handelsplan · " + shown.underlyingInstrument().label());
        status.setText(shown.underlying().isEmpty()
                ? "Der Basiswert ist nicht eindeutig zugeordnet. Bis dahin wird nichts auf andere Produkte desselben Basiswerts angerechnet."
                : "");
        observations.show(shown, instrument != null && InstrumentRef.of(instrument).sameInstrument(shown.underlyingInstrument())
                ? instrument : null, current);
        resolveProduct(shown, version);
    }

    private void fill(Thesis thesis, String chartDeviation) {
        event.setText(thesis == null ? "" : thesis.event());
        source.setText(thesis == null ? "" : thesis.source());
        published.setText(thesis == null || thesis.publishedAt() == null ? ""
                : TradingText.date(thesis.publishedAt().atZone(java.time.ZoneId.systemDefault()).toLocalDate()));
        direction.setValue(thesis == null ? Direction.LONG : thesis.direction());
        move.setText(thesis == null ? "" : TradingText.input(thesis.expectedMovePercent()));
        targetPrice.setText(thesis == null ? "" : TradingText.input(thesis.targetPrice()));
        deadline.setText(thesis == null || thesis.deadline() == null ? "" : TradingText.date(thesis.deadline()));
        holdingDays.setText(thesis == null || thesis.maxHoldingDays() <= 0 ? "" : String.valueOf(thesis.maxHoldingDays()));
        regime.setText(thesis == null ? "" : thesis.marketRegime());
        overreaction.setText(thesis == null ? "" : thesis.overreaction());
        assumption.setText(thesis == null ? "" : thesis.persistingAssumption());
        invalidation.setText(thesis == null ? "" : thesis.invalidation());
        counter.setText(thesis == null ? "" : String.join("\n", thesis.counterArguments()));
        deviation.setText(chartDeviation);
    }

    private void setEditable(boolean editable) {
        for (javafx.scene.control.TextInputControl control : List.of(event, source, published, move, targetPrice, deadline,
                holdingDays, regime, overreaction, assumption, invalidation, counter)) {
            control.setEditable(editable);
        }
        direction.setDisable(!editable);
    }

    /** The thesis as it stands in the form; the moment of notice stays that of the first version. */
    private Thesis thesisFromForm(Thesis previous) {
        Instant now = desk.environment().clock().instant();
        Instant publishedAt = TradingText.parseDate(published.getText())
                .map(day -> day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()).orElse(null);
        List<String> arguments = Arrays.stream(counter.getText().split("\\R")).map(String::strip).filter(line -> !line.isEmpty()).toList();
        int days = TradingText.parse(holdingDays.getText()).map(BigDecimal::intValue).orElse(0);
        return new Thesis(event.getText().strip(), publishedAt, previous == null ? now : previous.noticedAt(), source.getText().strip(),
                overreaction.getText().strip(), assumption.getText().strip(), invalidation.getText().strip(), arguments,
                direction.getValue(), TradingText.parse(move.getText()).orElse(null), TradingText.parse(targetPrice.getText()).orElse(null),
                TradingText.parseDate(deadline.getText()).orElse(null), regime.getText().strip(), days,
                previous == null ? Thesis.Origin.MANUAL : previous.origin());
    }

    /** What is still missing before the thesis may be stored; empty when it is complete. */
    private List<String> missing(Thesis thesis) {
        List<String> missing = new ArrayList<>();
        if (thesis.event().isEmpty()) missing.add("das Ereignis");
        if (thesis.overreaction().isEmpty()) missing.add("weshalb die Reaktion überzogen sein könnte");
        if (thesis.persistingAssumption().isEmpty()) missing.add("welche Annahme bestehen bleibt");
        if (thesis.invalidation().isEmpty()) missing.add("was die These entkräftet");
        if (thesis.expectedMovePercent() == null && thesis.targetPrice() == null) missing.add("die erwartete Bewegung oder ein Kursziel");
        if (thesis.deadline() == null) missing.add("die Frist");
        return missing;
    }

    private void save() {
        Thesis previous = plan == null ? null : plan.current().thesis();
        Thesis thesis = thesisFromForm(previous);
        List<String> missing = missing(thesis);
        if (!missing.isEmpty()) {
            status.setText("Es fehlt noch: " + String.join(", ", missing) + ".");
            return;
        }
        try {
            if (plan == null) {
                if (instrument == null) return;
                TradePlan opened = desk.plans().open(InstrumentRef.of(instrument), thesis, TradePlan.OpenedFrom.OTHER);
                observations.planCreated(opened, instrument, trigger);
                trigger = null;
                showPlan(opened, opened.current().number());
                status.setText("Plan angelegt. Die These bleibt in Version 1 unverändert erhalten.");
                return;
            }
            String current = plan.current().chartDeviation();
            boolean thesisChanged = !thesis.equals(previous);
            boolean deviationChanged = !deviation.getText().strip().equals(current);
            if (!thesisChanged && !deviationChanged) {
                status.setText("Nichts geändert.");
                return;
            }
            if (reason.getText().isBlank()) {
                status.setText("Bitte den Grund der Änderung angeben. Die frühere Version bleibt erhalten.");
                reason.requestFocus();
                return;
            }
            PlanChange change = new PlanChange(thesisChanged ? thesis : null, null, deviationChanged ? deviation.getText().strip() : null,
                    null, null, null, null, null, null);
            TradePlan revised = desk.plans().revise(plan.id(), change, reason.getText().strip());
            showPlan(revised, revised.current().number());
            status.setText("Version " + revised.current().number() + " gespeichert.");
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Der Plan konnte nicht gespeichert werden." : failure.getMessage());
        }
    }

    /** Take a product into the plan as a new version; the terms are frozen as they were read. */
    public void chooseProduct(InstrumentRef product, DerivativeTerms terms) {
        if (plan == null) {
            status.setText("Erst die These festhalten, dann das Produkt wählen.");
            return;
        }
        try {
            TradePlan revised = desk.plans().revise(plan.id(), PlanChange.product(product, terms, null),
                    "Produkt gewählt: " + product.label());
            showPlan(revised, revised.current().number());
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Das Produkt konnte nicht übernommen werden." : failure.getMessage());
        }
    }

    private void changeState(ThesisState state) {
        if (plan == null) return;
        if (reason.getText().isBlank()) {
            status.setText("Bitte zuerst den Grund angeben (Feld „Grund der Änderung“).");
            reason.requestFocus();
            return;
        }
        try {
            TradePlan revised = desk.plans().revise(plan.id(), PlanChange.state(state), reason.getText().strip());
            showPlan(revised, revised.current().number());
            status.setText("These " + state.label() + ". Ein Verkauf wird dadurch nur vorgeschlagen, nie gesendet.");
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Der Stand konnte nicht geändert werden." : failure.getMessage());
        }
    }

    private record Resolved(InstrumentRef reference, List<Listing> listings, String issuer, String group, String instrumentId) {
    }

    private void resolveProduct(TradePlan shown, PlanVersion version) {
        InstrumentRef reference = version.product().orElse(shown.underlyingInstrument());
        boolean own = version.product().isPresent();
        productLine.setText(own ? reference.label() + (reference.wkn().isEmpty() ? "" : " · WKN " + reference.wkn())
                : "Kein Produkt gewählt. Die Vorschau rechnet mit dem Basiswert " + reference.label() + ".");
        Optional<DerivativeTerms> terms = version.productTerms();
        Listing fallback = !own && instrument != null && InstrumentRef.of(instrument).sameInstrument(reference) ? instrumentListing : null;
        String issuerHint = !own && instrument != null ? instrument.issuer() : "";
        async.run(() -> {
            Optional<Instrument> found = desk.data().instrument(reference);
            List<Listing> listings = new ArrayList<>(desk.data().listings(reference));
            if (listings.isEmpty() && fallback != null) listings.add(fallback);
            String issuer = terms.map(DerivativeTerms::issuer).filter(text -> text != null && !text.isEmpty())
                    .orElse(found.map(Instrument::issuer).filter(text -> !text.isEmpty()).orElse(issuerHint));
            String group = ProductGroups.of(terms.orElse(null), found.orElse(own ? null : instrument));
            String id = found.map(Instrument::id).orElse(reference.instrumentId());
            return new Resolved(reference, listings, issuer, group, id);
        }, resolved -> {
            if (plan == null || !plan.id().equals(shown.id())) return;
            productListings = resolved.listings();
            if (productListings.isEmpty()) {
                venueChip.setVisible(false);
                exit.show(null, null, "");
                entry.show(null, null);
                status.setText("Für " + reference.label() + " ist kein Handelsplatz bekannt. Ohne Handelsplatz gibt es keine Kostenvorschau.");
                return;
            }
            productListing = productListings.stream().filter(listing -> listing.equals(productListing)).findFirst().orElse(productListings.get(0));
            showExit(resolved);
        }, failure -> status.setText(failure.getMessage() == null ? "Das Produkt konnte nicht geladen werden." : failure.getMessage()));
    }

    private Resolved lastResolved;

    private void showExit(Resolved resolved) {
        lastResolved = resolved;
        venueChip.setVisible(productListings.size() > 1);
        venueChip.setValue(productListing.venue());
        Listing listing = productListing;
        PlanId id = plan.id();
        exit.setVenues(productListings);
        async.run(() -> desk.data().priceGrid(listing), grid -> {
            if (plan == null || !plan.id().equals(id)) return;
            entry.show(plan, new ExitPlanModel.Product(listing, resolved.issuer(), resolved.group(), grid));
            exit.show(new ExitPlanModel.Product(listing, resolved.issuer(), resolved.group(), grid),
                    id.value() + "|" + resolved.reference().key() + "|" + listing.exchangeId(), resolved.instrumentId());
        }, failure -> exit.show(new ExitPlanModel.Product(listing, resolved.issuer(), resolved.group(), PriceGrid.unknown()),
                id.value() + "|" + resolved.reference().key() + "|" + listing.exchangeId(), resolved.instrumentId()));
    }

    /** Fill the order ticket with a planned sale. Nothing is sent; the user decides there. */
    private void prepareSale(ExitPlanView.TicketRequest request) {
        if (workspace == null || lastResolved == null || lastResolved.instrumentId().isEmpty()) {
            status.setText("Das Produkt ist beim Broker nicht gefunden; die Ordermaske kann nicht vorbelegt werden.");
            return;
        }
        workspace.execute(WorkspaceCommand.SelectInstrument.byId(WorkspaceState.DEFAULT_GROUP, lastResolved.instrumentId()))
                .thenAccept(selected -> {
                    if (!selected.ok()) return;
                    workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
                    workspace.execute(new WorkspaceCommand.PrepareOrder(WorkspaceState.DEFAULT_GROUP, OrderDraft.Side.SELL,
                            OrderDraft.Type.LIMIT, request.quantity(), request.limit(), null, null));
                });
    }

    /**
     * In demo mode the broker's search knows none of the demo instruments, so the demo underlying
     * and its reference product are offered here; with them the whole path can be walked offline.
     */
    private void addDemoEntries(List<MenuItem> items) {
        var demoMarket = com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket.UNDERLYING;
        if (!items.isEmpty()) items.add(new SeparatorMenuItem());
        MenuItem underlying = new MenuItem("Neuer Plan für " + demoMarket.name() + " (Demo)");
        underlying.setId("plan-demo-underlying");
        underlying.setOnAction(action -> {
            instrument = demoMarket;
            instrumentListing = desk.data().listings(InstrumentRef.of(demoMarket)).stream().findFirst().orElse(null);
            showDraft();
        });
        items.add(underlying);
        MenuItem product = new MenuItem("Demo-Produkt in den Plan übernehmen (Demo Discount-Call 1)");
        product.setId("plan-demo-product");
        product.setDisable(plan == null);
        product.setOnAction(action -> chooseProduct(com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.PRODUCT,
                com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.referenceTerms()));
        items.add(product);
    }

    /** The entries of the plan selector, as its menu shows them. */
    public List<MenuItem> planEntries() {
        return planMenu();
    }

    private List<MenuItem> planMenu() {
        List<MenuItem> items = new ArrayList<>();
        for (TradePlan candidate : desk.plans().plans()) {
            MenuItem item = new MenuItem(candidate.underlyingInstrument().label() + " · These " + candidate.current().state().label()
                    + " · " + TradingText.stamp(candidate.current().createdAt()));
            item.setOnAction(action -> showPlan(candidate, candidate.current().number()));
            items.add(item);
        }
        Selection focus = workspace == null ? null : workspace.focusSelection().orElse(null);
        if (focus != null) {
            if (!items.isEmpty()) items.add(new SeparatorMenuItem());
            MenuItem fresh = new MenuItem("Neuer Plan für " + focus.instrument().name());
            fresh.setOnAction(action -> {
                instrument = focus.instrument();
                instrumentListing = focus.listing();
                showDraft();
            });
            items.add(fresh);
        }
        if (desk.mode() == com.aresstack.aitrader.domain.trading.TradingMode.DEMO) addDemoEntries(items);
        if (items.isEmpty()) {
            MenuItem none = new MenuItem("Noch keine Pläne");
            none.setDisable(true);
            items.add(none);
        }
        return items;
    }

    private List<MenuItem> versionMenu() {
        List<MenuItem> items = new ArrayList<>();
        if (plan == null) return items;
        for (PlanVersion version : plan.versions()) {
            MenuItem item = new MenuItem("Version " + version.number() + " · " + TradingText.stamp(version.createdAt())
                    + (version.reason().isEmpty() ? "" : " · " + version.reason()));
            item.setOnAction(action -> showPlan(plan, version.number()));
            items.add(item);
        }
        return items;
    }

    private List<MenuItem> stateMenu() {
        List<MenuItem> items = new ArrayList<>();
        if (plan == null) return items;
        ThesisState current = plan.current().state();
        for (ThesisState state : ThesisState.values()) {
            if (state == current) continue;
            MenuItem item = new MenuItem(switch (state) {
                case ACTIVE -> "These wieder aktiv";
                case REFUTED -> "These ist widerlegt";
                case EXPIRED -> "Frist ist abgelaufen";
                case CLOSED -> "Plan abschließen";
            });
            item.setOnAction(action -> changeState(state));
            items.add(item);
        }
        return items;
    }

    private List<MenuItem> venueMenu() {
        List<MenuItem> items = new ArrayList<>();
        for (Listing listing : productListings) {
            MenuItem item = new MenuItem(listing.venue());
            item.setOnAction(action -> {
                productListing = listing;
                if (lastResolved != null && plan != null) showExit(lastResolved);
            });
            items.add(item);
        }
        return items;
    }

    @Override public void close() {
        closed = true;
        planChanges.close();
        async.close();
        exit.close();
        entry.close();
        observations.close();
    }
}
