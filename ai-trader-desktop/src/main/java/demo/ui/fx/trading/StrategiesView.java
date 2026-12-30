package demo.ui.fx.trading;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.PastOfSecurity;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.evidence.EvidenceCard;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Orientation;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Which strategies work at the security in focus. Opening the window checks all of them at once
 * against the past years and ranks them next to simply holding; what gives a buy signal right now
 * stands at the top. One click shows what a strategy did there, one more takes it into the trade
 * plan. A signal is no order.
 */
public final class StrategiesView extends BorderPane implements AutoCloseable {
    /** What the strategies are for: getting in or getting out. */
    enum Side { BUY, SELL }

    private static final String SIDE = "strategies.side", YEARS = "strategies.years", SETTINGS = "strategies.settings", PICKED = "strategies.picked.";
    private static final int DEFAULT_YEARS = 5;
    /** Below this width the detail stands under the list instead of beside it. */
    private static final double NARROW = 860;
    private static final double LOW = 480;

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final TradingDesk desk;
    private final TradingWorkbench workbench;
    private final WindowMemory memory;
    private final Async reading;
    private final Async checking;
    private final Evidence evidence;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Strategien");
    private final ChoiceMenu<Side> side = new ChoiceMenu<>("Strategien zum Kaufen oder zum Verkaufen");
    private final ChoiceMenu<Integer> years = new ChoiceMenu<>("Wie weit die Prüfung zurückreicht");
    private final Hyperlink verdict = new Hyperlink();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final StrategyTable buying;
    private final StrategyTable selling;
    private final StrategyRulePane rule;
    private final StrategyExactCheck exact;
    private final StrategyDetail detail;
    private final SplitPane split = new SplitPane();
    private final PauseTransition typed = new PauseTransition(Duration.millis(250));
    private final Map<String, StrategySpec> edited = new LinkedHashMap<>();
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final ChangeListener<PlanId> planChanged = (observable, before, after) -> recheck();

    private Instrument instrument;
    private Listing listing;
    private PastOfSecurity past;
    private StrategyReview review;
    private Optional<TradePlan> plan = Optional.empty();
    private boolean filling;
    private boolean closed;

    /** Everything one reading brings, so that the picture changes once. */
    private record Loaded(PastOfSecurity past, Optional<TradePlan> plan, StrategyReview review) {
    }

    public StrategiesView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        desk = context.trading();
        workbench = TradingWorkbench.of(context);
        memory = workbench.windows();
        reading = new Async(context.worker());
        checking = new Async(context.worker());
        evidence = context.research().find(Evidence.class).orElseGet(Evidence::none);
        getStyleClass().add("strategies-view");
        setId("strategies-view");
        for (StrategySpec kept : memory.read(SETTINGS, StrategySpec[].class).orElse(new StrategySpec[0])) {
            if (desk.strategies().defaults(kept.strategyId()).isPresent()) edited.put(kept.strategyId(), kept);
        }

        rule = new StrategyRulePane(desk.strategies()::validate, this::settingsChanged);
        exact = new StrategyExactCheck(desk, context.worker(), () -> plan);
        detail = new StrategyDetail(rule, exact, this::takeIntoPlan);
        detail.chart().setLoading(busy::isVisible);
        buying = new StrategyTable("strategies-buy", false, this::evidence);
        selling = new StrategyTable("strategies-sell", true, this::evidence);
        for (StrategyTable table : List.of(buying, selling)) {
            table.view().getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> {
                if (!filling) picked(table, after);
            });
        }

        setTop(toolbar());
        split.setId("strategies-split");
        split.getItems().addAll(new StackPane(buying.view(), selling.view()), TradingUi.scroll(detail));
        ((javafx.scene.control.ScrollPane) split.getItems().get(1)).setFitToHeight(true);
        split.setDividerPositions(0.5);
        SplitPane.setResizableWithParent(split.getItems().get(0), true);
        widthProperty().addListener(observable -> turn());
        heightProperty().addListener(observable -> turn());
        setCenter(split);

        typed.setOnFinished(event -> recheck());
        workbench.activePlanProperty().addListener(planChanged);
        context.research().find(TraderProfiles.class).ifPresent(profiles -> subscriptions.add(profiles.onChange(profile -> Platform.runLater(this::read))));
        // Strategies on patterns look for them like the chart does, so its strictness changes what they find.
        Runnable following = PatternRules.observe(() -> Platform.runLater(this::recheck));
        subscriptions.add(following::run);
        subscriptions.add(evidence.observe(() -> Platform.runLater(() -> {
            if (!closed) fill();
        })));

        showSide();
        Selection focus = workspace == null ? null : workspace.focusSelection().orElse(null);
        showInstrument(focus == null ? null : focus.instrument(), focus == null ? null : focus.listing());
    }

    private Toolbar toolbar() {
        side.setId("strategies-side");
        side.add(Side.BUY, "Kaufen").add(Side.SELL, "Verkaufen");
        side.setWanted(memory.read(SIDE, Side.class).orElse(Side.BUY));
        side.setOnChosen(chosen -> {
            memory.keep(SIDE, chosen);
            showSide();
        });
        years.setId("strategies-years");
        years.add(1, "1 Jahr").add(3, "3 Jahre").add(5, "5 Jahre").add(10, "10 Jahre");
        years.setWanted(memory.read(YEARS, Integer.class).orElse(DEFAULT_YEARS));
        years.setOnChosen(chosen -> {
            memory.keep(YEARS, chosen);
            read();
        });
        verdict.setId("strategy-verdict");
        verdict.getStyleClass().add("strategies-verdict");
        verdict.setOnAction(action -> showSignal());
        AdvisorMay.press(verdict);
        busy.setId("strategies-busy");
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        busy.setMinSize(14, 14);
        busy.setVisible(false);
        Toolbar bar = new Toolbar(side, years, busy, verdict);
        bar.spacer();
        bar.getChildren().add(TradingUi.modeBadge(desk.mode()));
        InstrumentDrag.target(bar, transfer -> {
            if (transfer.resolved()) showInstrument(transfer.instrument(), transfer.listing());
        });
        return bar;
    }

    /** List and detail side by side where there is room, else one above the other; a low window has none for that. */
    private void turn() {
        Orientation wanted = getWidth() < NARROW && getHeight() > LOW ? Orientation.VERTICAL : Orientation.HORIZONTAL;
        if (getWidth() <= 0 || getHeight() <= 0 || split.getOrientation() == wanted) return;
        split.setOrientation(wanted);
        split.setDividerPositions(wanted == Orientation.VERTICAL ? 0.38 : 0.5);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** What belongs into the menu of the window. */
    public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        items.add(shown().columns().menu());
        if (context.research().find(TraderProfiles.class).isPresent()) items.add(TraderProfilePane.menuItem(context.research(), this));
        MenuItem known = new MenuItem("Bekannte Strategien …");
        known.setOnAction(action -> showCoverage());
        items.add(known);
        MenuItem reset = new MenuItem("Alle Zahlen zurücksetzen");
        reset.setDisable(edited.isEmpty());
        reset.setOnAction(action -> {
            edited.clear();
            keepSettings();
            recheck();
        });
        items.add(reset);
        return items;
    }

    /** The purchases in the chart, for an advisor. */
    Presentable presentable() {
        return detail.chart().presentation();
    }

    private StrategyTable shown() {
        return side.value() == Side.SELL ? selling : buying;
    }

    private void showSide() {
        boolean sell = side.value() == Side.SELL;
        buying.view().setVisible(!sell);
        selling.view().setVisible(sell);
        fill();
    }

    // ---- reading and checking ----

    /** Check the strategies at another security; the same one again changes nothing. */
    public void showInstrument(Instrument selected, Listing venue) {
        boolean same = java.util.Objects.equals(selected, instrument) && java.util.Objects.equals(venue, listing);
        if (same && instrument != null) return;
        instrument = selected;
        listing = venue;
        past = null;
        review = null;
        plan = Optional.empty();
        title.set(selected == null ? "Strategien" : selected.name() + " – Strategien");
        fill();
        read();
    }

    private void read() {
        typed.stop();
        checking.invalidate();
        if (closed) return;
        if (instrument == null) {
            reading.invalidate();
            busy.setVisible(false);
            sayVerdict();
            return;
        }
        Instrument target = instrument;
        Listing venue = listing;
        int back = years.value();
        Money stake = context.research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard).stakePerTrade();
        DailyHistory kept = context.research().find(DailyHistory.class).orElse(null);
        Map<String, StrategySpec> specs = Map.copyOf(edited);
        busy.setVisible(true);
        sayVerdict();
        reading.run(() -> {
            PastOfSecurity read = PastOfSecurity.read(desk, target, venue, back, stake, kept);
            Optional<TradePlan> known = planFor(target);
            return new Loaded(read, known, read.check(desk, known, specs));
        }, this::show, this::failed);
    }

    /** The prices are the same, a setting or the plan is not. */
    private void recheck() {
        if (closed || past == null) return;
        PastOfSecurity known = past;
        Instrument target = instrument;
        Map<String, StrategySpec> specs = Map.copyOf(edited);
        busy.setVisible(true);
        checking.run(() -> {
            Optional<TradePlan> current = planFor(target);
            return new Loaded(known, current, known.check(desk, current, specs));
        }, this::show, this::failed);
    }

    private void show(Loaded loaded) {
        busy.setVisible(false);
        past = loaded.past();
        plan = loaded.plan();
        review = loaded.review();
        fill();
    }

    private void failed(Throwable failure) {
        busy.setVisible(false);
        verdict.setText(failure.getMessage() == null ? "Die Prüfung hat nicht geklappt." : failure.getMessage());
        verdict.setDisable(true);
    }

    /** The plan being worked on when it is about this security, else the newest one that is. */
    private Optional<TradePlan> planFor(Instrument target) {
        InstrumentRef reference = InstrumentRef.of(target);
        PlanId active = workbench.activePlanProperty().get();
        Optional<TradePlan> working = active == null ? Optional.empty() : desk.plans().plan(active).filter(candidate -> about(candidate, reference));
        if (working.isPresent()) return working;
        return desk.plans().plans().stream().filter(candidate -> about(candidate, reference) && candidate.current().state() == ThesisState.ACTIVE)
                .max(Comparator.comparing(candidate -> candidate.current().createdAt()));
    }

    private static boolean about(TradePlan plan, InstrumentRef reference) {
        return plan.underlyingInstrument().sameInstrument(reference);
    }

    // ---- what is on screen ----

    /** Fill list, answer and detail from what is known; nothing jumps when only the figures change. */
    private void fill() {
        LocalDate today = past == null ? LocalDate.now(desk.environment().clock()) : past.today();
        ZoneId zone = past == null || past.calendar() == null ? ZoneId.systemDefault() : past.calendar().zone();
        filling = true;
        try {
            List<StrategyRow> rows = new ArrayList<>();
            List<StrategyRow> sells = new ArrayList<>();
            for (StrategyDefinition strategy : desk.strategies().catalog()) {
                if (strategy.kind() == StrategyDefinition.Kind.EXIT) sells.add(StrategyRow.sell(strategy, review, plan, today, zone));
                else rows.add(StrategyRow.buy(strategy, review, today, zone));
            }
            if (review != null && review.complete()) rows.add(StrategyRow.hold(review));
            rows.sort(StrategyRow.BEST_FIRST);
            sells.sort(StrategyRow.SELLING_FIRST);
            String isin = instrument == null ? "" : instrument.isin();
            buying.show(rows, evidence.status().hasResults() && !isin.isBlank());
            selling.show(sells, evidence.status().hasResults() && !isin.isBlank());
            select(buying);
            select(selling);
        } finally {
            filling = false;
        }
        sayVerdict();
        showDetail(shown().view().getSelectionModel().getSelectedItem());
    }

    private void select(StrategyTable table) {
        String wanted = memory.text(PICKED + (table == selling ? Side.SELL : Side.BUY), "");
        TableView<StrategyRow> view = table.view();
        StrategyRow row = view.getItems().stream().filter(candidate -> candidate.id().equals(wanted)).findFirst()
                .orElseGet(() -> table.firstPick(review));
        if (row != null) view.getSelectionModel().select(row);
    }

    private void picked(StrategyTable table, StrategyRow row) {
        if (row == null) return;
        memory.keep(PICKED + (table == selling ? Side.SELL : Side.BUY), row.id());
        if (table == shown()) showDetail(row);
    }

    private void sayVerdict() {
        boolean sell = side.value() == Side.SELL;
        String text;
        boolean signal = false;
        if (desk.strategies().catalog().isEmpty()) text = "Die Strategien sind hier nicht verfügbar.";
        else if (instrument == null) text = "";
        else if (review == null) text = "Wird geprüft …";
        else if (!review.complete()) text = StrategyWords.verdict(review);
        else if (sell) {
            List<String> now = selling.view().getItems().stream().filter(StrategyRow::signal).map(StrategyRow::name).toList();
            text = StrategyWords.sellVerdict(now);
            signal = !now.isEmpty();
        } else {
            text = StrategyWords.verdict(review);
            signal = !review.buying().isEmpty();
        }
        verdict.setText(text);
        verdict.setDisable(!signal);
        verdict.setTooltip(signal ? new Tooltip("Zeigt die Strategie") : null);
    }

    /** From the answer to the strategy it is about. */
    private void showSignal() {
        shown().view().getItems().stream().filter(StrategyRow::signal).findFirst().ifPresent(row -> {
            shown().view().getSelectionModel().select(row);
            shown().view().scrollTo(row);
        });
    }

    private void showDetail(StrategyRow row) {
        if (row == null) return;
        StrategyDefinition strategy = row.strategy();
        StrategySpec standard = strategy == null ? null : desk.strategies().defaults(strategy.id()).orElse(null);
        StrategySpec spec = strategy == null ? null : edited.getOrDefault(strategy.id(), standard);
        exact.about(spec, instrument, listing);
        detail.show(strategy, row.holding(), row.trial(), spec, standard, instrument == null ? null : past, review);
        String isin = instrument == null ? "" : instrument.isin();
        Optional<EvidenceReport> known = evidence(row);
        detail.evidence(known.map(StrategyWords::everywhere).orElse(""),
                known.map(report -> EvidenceText.sentence(report) + "\n" + EvidenceText.basis(report)).orElse(""),
                anchor -> EvidenceCard.open(context.research(), anchor, subject(row), isin));
        if (row.holding() || strategy == null || strategy.kind() == StrategyDefinition.Kind.COMPARISON) {
            detail.planAction("", "Daraus entsteht kein Handelsplan.");
        } else if (instrument == null) {
            detail.planAction("", "Erst einen Wert wählen.");
        } else if (strategy.kind() == StrategyDefinition.Kind.EXIT) {
            detail.planAction("Als Ausstieg in den Handelsplan übernehmen", plan.isPresent() ? "" : "Für " + instrument.name() + " gibt es noch keinen Handelsplan.");
        } else {
            detail.planAction(plan.isPresent() ? "Als Einstieg in den Handelsplan übernehmen" : "Mit dieser Strategie einen Handelsplan anlegen", "");
        }
    }

    private Optional<EvidenceReport> evidence(StrategyRow row) {
        if (row.strategy() == null || instrument == null || instrument.isin().isBlank()) return Optional.empty();
        String id = subject(row);
        return id.isEmpty() ? Optional.empty() : evidence.closest(id, evidence.situation(instrument.isin()));
    }

    /** What the track record is kept under; empty for a rule that needs a position. */
    private static String subject(StrategyRow row) {
        return row.strategy().kind() == StrategyDefinition.Kind.EXIT
                ? CatalogStrategyIds.entryOf(row.strategy().id()).map(EvidenceIds::strategySell).orElse("")
                : EvidenceIds.strategyBuy(row.strategy().id());
    }

    // ---- settings ----

    private void settingsChanged(StrategySpec spec) {
        StrategySpec standard = desk.strategies().defaults(spec.strategyId()).orElse(null);
        if (standard != null && standard.parameters().equals(spec.parameters())) edited.remove(spec.strategyId());
        else edited.put(spec.strategyId(), spec);
        keepSettings();
        typed.playFromStart();
    }

    private void keepSettings() {
        memory.keep(SETTINGS, edited.isEmpty() ? null : edited.values().toArray(new StrategySpec[0]));
    }

    /** The settings of the strategy on screen; empty for the comparison with holding. */
    public Optional<StrategySpec> spec() {
        StrategyRow row = shown().view().getSelectionModel().getSelectedItem();
        if (row == null || row.strategy() == null) return Optional.empty();
        return Optional.ofNullable(edited.get(row.strategy().id())).or(() -> desk.strategies().defaults(row.strategy().id()));
    }

    /** Check now instead of after the typing pause, e.g. in a test. */
    public void evaluateNow() {
        typed.stop();
        if (past == null) read();
        else recheck();
    }

    // ---- into the plan ----

    private void takeIntoPlan() {
        StrategyRow row = shown().view().getSelectionModel().getSelectedItem();
        Optional<StrategySpec> chosen = spec();
        if (row == null || row.strategy() == null || chosen.isEmpty() || instrument == null) return;
        StrategyDefinition strategy = row.strategy();
        if (plan.isEmpty()) {
            TradingWorkbench.PlanRequest about = TradingWorkbench.PlanRequest.about(instrument, listing);
            TradingActions.plan(context, workspace, strategy.kind() == StrategyDefinition.Kind.EXIT ? about.leaving(chosen.get())
                    : about.with(new PlanIdea(PlanIdea.Kind.STRATEGY, strategy.name() + ": " + strategy.summary(), "", null, null, chosen.get(), List.of())));
            return;
        }
        TradePlan current = plan.get();
        PlanChange change;
        if (strategy.kind() == StrategyDefinition.Kind.EXIT) {
            List<StrategySpec> exits = new ArrayList<>(current.current().exits());
            exits.removeIf(existing -> existing.strategyId().equals(strategy.id()));
            exits.add(chosen.get());
            change = new PlanChange(null, null, null, null, null, null, null, exits, null);
        } else {
            change = new PlanChange(null, null, null, null, null, null, chosen.get(), null, null);
        }
        try {
            desk.plans().revise(current.id(), change, strategy.name() + " übernommen");
            workbench.activePlanProperty().set(current.id());
            TradingActions.openPlan(workspace);
            recheck();
        } catch (RuntimeException failure) {
            verdict.setText(failure.getMessage() == null ? "Das ließ sich nicht übernehmen." : failure.getMessage());
            verdict.setDisable(true);
        }
    }

    /** The list this catalogue follows, and what of it is not here; for whoever misses a strategy. */
    private void showCoverage() {
        TableView<CoverageRow> table = new TableView<>();
        table.setId("strategy-coverage");
        TradingUi.column(table, "Strategie", 260, CoverageRow::name);
        TradingUi.column(table, "Stand", 150, row -> switch (row.status()) {
            case IMPLEMENTED -> "dabei";
            case PLANNED -> "fehlt noch";
            case NOT_DEFINABLE -> "nicht eindeutig festgelegt";
        });
        TradingUi.column(table, "Anmerkung", 420, CoverageRow::note);
        table.getItems().setAll(desk.strategies().coverage());
        table.setPrefSize(860, 460);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Bekannte Strategien");
        dialog.getDialogPane().setContent(table);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        if (getScene() != null) dialog.initOwner(getScene().getWindow());
        Dialogs.decorate(dialog).show();
    }

    StrategyDetail detail() {
        return detail;
    }

    @Override public void close() {
        closed = true;
        typed.stop();
        workbench.activePlanProperty().removeListener(planChanged);
        subscriptions.forEach(Subscription::close);
        reading.close();
        checking.close();
        detail.close();
    }
}
