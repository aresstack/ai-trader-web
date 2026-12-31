package demo.ui.fx.trading;

import com.aresstack.aitrader.analysis.evidence.StrategyRecord;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.PastOfSecurity;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanIdeas;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.evidence.EvidenceCard;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.ui.WhenSeen;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Which strategies work at the security in focus. Opening the window checks all of them at once
 * against the past years and ranks them next to simply holding; what gives a buy signal right now
 * stands at the top. One click shows what a strategy did there, one more takes it into the trade
 * plan. A signal is no order.
 */
public final class StrategiesView extends BorderPane implements AutoCloseable {
    /** What the strategies are for: getting in or getting out. */
    enum Side { BUY, SELL }

    private static final String SIDE = "strategies.side", YEARS = "strategies.years", PICKED = "strategies.picked.";
    private static final int DEFAULT_YEARS = 5;
    private static final PseudoClass UNPROVEN = PseudoClass.getPseudoClass("unproven");
    /** Below this width the detail stands under the list instead of beside it, unless the window is too low for that. */
    private static final double NARROW = 860;
    private static final double LOW = 480;
    /** Side by side the names would be cut below this width, so there the detail stands under the list in any case. */
    private static final double SLIM = 700;

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final TradingDesk desk;
    private final TradingWorkbench workbench;
    private final WindowMemory memory;
    private final StrategySettings settings;
    private final Supplier<Instrument> chosen;
    private final Async reading;
    private final Async checking;
    private final Evidence evidence;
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
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final ChangeListener<PlanId> planChanged = (observable, before, after) -> recheck();

    private Instrument instrument;
    private Listing listing;
    private PastOfSecurity past;
    private StrategyReview review;
    private Optional<TradePlan> plan = Optional.empty();
    /** The list is only written while somebody sees it: every new hit rate and every change of the plan asks for it. */
    private final WhenSeen writing = new WhenSeen(this, this::write);
    private boolean filling;
    /** A changed number sorts the list anew; the strategy it belongs to is not to slip out of sight. */
    private boolean keepInSight;
    private boolean closed;

    /** Everything one reading brings, so that the picture changes once. */
    private record Loaded(PastOfSecurity past, Optional<TradePlan> plan, StrategyReview review) {
    }

    /** @param chosen what the user has chosen in the window: the share that is checked, or a warrant on it; {@code null} for nothing */
    public StrategiesView(DesktopContext context, FxWorkspace workspace, Supplier<Instrument> chosen) {
        this.context = context;
        this.workspace = workspace;
        this.chosen = chosen;
        desk = context.trading();
        workbench = TradingWorkbench.of(context);
        memory = workbench.windows();
        settings = workbench.strategySettings();
        reading = new Async(context.worker());
        checking = new Async(context.worker());
        evidence = context.research().find(Evidence.class).orElseGet(Evidence::none);
        getStyleClass().add("strategies-view");
        setId("strategies-view");

        rule = new StrategyRulePane(desk.strategies()::validate, this::settingsChanged);
        exact = new StrategyExactCheck(desk, context.worker(), () -> plan);
        detail = new StrategyDetail(rule, exact, this::takeIntoPlan, this::tryOut);
        detail.chart().setLoading(busy::isVisible);
        buying = new StrategyTable("strategies-buy", false, this::hitRate);
        selling = new StrategyTable("strategies-sell", true, this::hitRate);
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
        subscriptions.add(settings.onChange(typed::playFromStart)::run);
        // What could not be read without the login comes by itself after it.
        subscriptions.add(Offline.follow(context.connection(), () -> {
            if (instrument != null && !Offline.is(context.connection())) read();
            else fill();
        }));
        showSide();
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
        verdict.setOnAction(action -> {
            if (loginHelps()) context.connection().connect();
            else showMeant();
        });
        AdvisorMay.press(verdict);
        busy.setId("strategies-busy");
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        busy.setMinSize(14, 14);
        busy.setVisible(false);
        Toolbar bar = new Toolbar(side, years, busy, verdict);
        bar.spacer();
        bar.getChildren().add(TradingUi.modeBadge(desk.mode()));
        return bar;
    }

    /** List and detail side by side where there is room, else one above the other; a low window has none for that. */
    private void turn() {
        Orientation wanted = getWidth() < SLIM || getWidth() < NARROW && getHeight() > LOW ? Orientation.VERTICAL : Orientation.HORIZONTAL;
        if (getWidth() <= 0 || getHeight() <= 0 || split.getOrientation() == wanted) return;
        split.setOrientation(wanted);
        split.setDividerPositions(wanted == Orientation.VERTICAL ? getHeight() > LOW ? 0.38 : 0.5 : 0.5);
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
        reset.setDisable(settings.changed().isEmpty());
        reset.setOnAction(action -> {
            settings.reset();
            evaluateNow();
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

    /**
     * Check the strategies at another security; the same one again changes nothing.
     *
     * @param selected a share or an index, never a product on one: the past of a warrant tells nothing about a rule
     * @param venue    {@code null} for the one the user prefers
     */
    public void showInstrument(Instrument selected, Listing venue) {
        boolean same = java.util.Objects.equals(selected, instrument) && (venue == null || venue.equals(listing));
        if (same && instrument != null) return;
        instrument = selected;
        listing = venue;
        past = null;
        review = null;
        plan = Optional.empty();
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
        Map<String, StrategySpec> specs = settings.changed();
        busy.setVisible(true);
        sayVerdict();
        reading.run(() -> {
            Listing at = venue != null ? venue : context.listingPreference().choose(target, desk.data().listings(InstrumentRef.of(target))).orElse(null);
            PastOfSecurity read = PastOfSecurity.read(desk, target, at, back, stake, kept);
            Optional<TradePlan> known = planFor(target);
            return new Loaded(read, known, read.check(desk, known, specs));
        }, this::show, this::failed);
    }

    /** The prices are the same, a setting or the plan is not. */
    private void recheck() {
        if (closed || past == null) return;
        PastOfSecurity known = past;
        Instrument target = instrument;
        Map<String, StrategySpec> specs = settings.changed();
        busy.setVisible(true);
        checking.run(() -> {
            Optional<TradePlan> current = planFor(target);
            return new Loaded(known, current, known.check(desk, current, specs));
        }, this::show, this::failed);
    }

    private void show(Loaded loaded) {
        busy.setVisible(false);
        past = loaded.past();
        listing = past.listing();
        plan = loaded.plan();
        review = loaded.review();
        fill();
    }

    private void failed(Throwable failure) {
        busy.setVisible(false);
        detail.chart().placeholder(gap());
        verdict.setDisable(!loginHelps());
        verdict.setText(loginHelps() ? Offline.LOGIN : failure.getMessage() == null ? "Die Prüfung hat nicht geklappt." : failure.getMessage());
    }

    /** Whether the prices are missing because nobody is logged in. */
    private boolean loginHelps() {
        return instrument != null && !busy.isVisible() && (past == null || past.daily().isEmpty()) && Offline.is(context.connection())
                && context.connection().state() == ConnectionController.State.DISCONNECTED;
    }

    /** What the picture says as long as there is nothing to draw. */
    private String gap() {
        if (busy.isVisible()) return "Kurse werden geladen …";
        // Before the login a security in the title may not have been looked up yet.
        if (Offline.is(context.connection())) return Offline.after("Tageskurse");
        return instrument == null ? "Noch kein Wert gewählt." : "Keine Tageskurse vorhanden.";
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

    private void fill() {
        writing.run();
    }

    /** Fill list, answer and detail from what is known; nothing jumps when only the figures change. */
    private void write() {
        if (closed) return;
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
        if (keepInSight && !busy.isVisible()) {
            keepInSight = false;
            shown().reveal();
        }
        sayVerdict();
        showDetail(shown().view().getSelectionModel().getSelectedItem());
    }

    private void select(StrategyTable table) {
        String wanted = memory.text(PICKED + (table == selling ? Side.SELL : Side.BUY), "");
        TableView<StrategyRow> view = table.view();
        StrategyRow row = view.getItems().stream().filter(candidate -> candidate.id().equals(wanted)).findFirst()
                .orElseGet(table::firstPick);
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
        if (desk.strategies().catalog().isEmpty()) text = "Die Strategien sind hier nicht verfügbar.";
        else if (instrument == null) text = "";
        else if (loginHelps()) text = Offline.LOGIN;
        else if (review == null) text = "Wird geprüft …";
        else if (sell && review.complete()) text = StrategyWords.sellVerdict(selling.view().getItems().stream().filter(StrategyRow::signal).map(StrategyRow::name).toList());
        else text = StrategyWords.verdict(review);
        StrategyRow row = review == null || !review.complete() ? null : meant().orElse(null);
        verdict.setText(text);
        verdict.setDisable(row == null && !loginHelps());
        // Only a signal that is worth something is shouted.
        verdict.pseudoClassStateChanged(UNPROVEN, row != null && !row.convincing());
        verdict.setTooltip(row == null ? null : PlanPriceField.tip("Zeigt „" + row.name() + "“." + (sell ? "" : "\n" + StrategyWords.provenMeans(review))));
    }

    /** The strategy the answer is about: the first whose signal is worth something, else one with a signal, else the best that has proven itself. */
    private Optional<StrategyRow> meant() {
        List<StrategyRow> rows = shown().view().getItems();
        return rows.stream().filter(StrategyRow::convincing).findFirst().or(() -> rows.stream().filter(StrategyRow::signal).findFirst())
                .or(() -> rows.stream().filter(StrategyRow::proven).findFirst());
    }

    private void showMeant() {
        meant().ifPresent(row -> {
            shown().view().getSelectionModel().select(row);
            shown().reveal();
        });
    }

    private void showDetail(StrategyRow row) {
        if (row == null) return;
        StrategyDefinition strategy = row.strategy();
        StrategySpec standard = strategy == null ? null : settings.standard(strategy.id()).orElse(null);
        StrategySpec spec = strategy == null ? null : settings.of(strategy.id()).orElse(null);
        exact.about(spec, instrument, listing);
        detail.show(strategy, row.holding(), row.trial(), row.signal() ? row.tip() : "", spec, standard, instrument == null ? null : past, review, gap());
        Optional<HitRate> rate = hitRate(row);
        detail.evidence(rate.map(HitRate::sentence).orElse(""), rate.map(HitRate::more).orElse(""),
                anchor -> measuredAs(row).ifPresent(signal -> EvidenceCard.open(context.research(), anchor, signal.id(), instrument.isin())));
        if (row.holding() || strategy == null || strategy.kind() == StrategyDefinition.Kind.COMPARISON) {
            detail.planAction("", "Daraus entsteht kein Handelsplan.");
        } else if (instrument == null) {
            detail.planAction("", "Erst einen Wert wählen.");
        } else if (strategy.kind() == StrategyDefinition.Kind.EXIT) {
            detail.planAction("Nimmt diesen Ausstieg in den Handelsplan auf", plan.isPresent() ? "" : "Für " + instrument.name() + " gibt es noch keinen Handelsplan.");
        } else {
            detail.planAction("Öffnet den Handelsplan mit dieser Strategie. Stopp, Ziel und Haltedauer kommen von ihr, sobald sie hier oft genug gekauft hat.", "");
        }
    }

    private Optional<HitRate> hitRate(StrategyRow row) {
        if (instrument == null || instrument.isin().isBlank()) return Optional.empty();
        return measuredAs(row).flatMap(signal -> evidence.closest(signal.id(), evidence.situation(instrument.isin()))
                .map(report -> new HitRate(report, signal.asSet(), EvidenceCard.warrants(context.research()))));
    }

    /** Which measured signal the strategy stands for with the settings it has here; empty for a rule that needs a position. */
    private Optional<StrategyRecord> measuredAs(StrategyRow row) {
        return row.holding() ? Optional.empty() : spec(row.strategy()).flatMap(spec -> StrategyRecord.of(row.strategy(), spec));
    }

    // ---- settings ----

    private void settingsChanged(StrategySpec spec) {
        keepInSight = true;
        settings.change(spec);
    }

    /** The settings of the strategy on screen; empty for the comparison with holding. */
    public Optional<StrategySpec> spec() {
        StrategyRow row = shown().view().getSelectionModel().getSelectedItem();
        return row == null || row.strategy() == null ? Optional.empty() : spec(row.strategy());
    }

    private Optional<StrategySpec> spec(StrategyDefinition strategy) {
        return settings.of(strategy.id());
    }

    /** Check now instead of after the typing pause, e.g. in a test. */
    public void evaluateNow() {
        typed.stop();
        if (past == null) read();
        else recheck();
    }

    // ---- into the plan ----

    /** The plan window shows what the strategy brings along; it is kept there, together with whatever the user makes of it. */
    private void takeIntoPlan() {
        StrategyRow row = shown().view().getSelectionModel().getSelectedItem();
        Optional<StrategySpec> wanted = spec();
        if (row == null || row.strategy() == null || wanted.isEmpty() || instrument == null) return;
        if (row.strategy().kind() == StrategyDefinition.Kind.EXIT) {
            TradingActions.plan(context, workspace, TradingWorkbench.PlanRequest.about(instrument, listing).leaving(wanted.get()));
            return;
        }
        TradingWorkbench.PlanRequest about = TradingActions.about(context, instrument, listing, chosen.get());
        StrategyTrial trial = row.trial().filter(made -> past != null && made.spec() != null).orElseGet(() -> StrategyTrial.notChecked(row.strategy(), wanted.get(), ""));
        TradingActions.plan(context, workspace, about.with(PlanIdeas.strategy(trial, past == null ? List.of() : past.daily().closedCandles(), desk.strategies())));
    }

    /** Over to the evaluation with this strategy and the same years. */
    private void tryOut() {
        StrategyRow row = shown().view().getSelectionModel().getSelectedItem();
        if (row == null || row.strategy() == null || instrument == null) return;
        Instrument paper = chosen.get();
        boolean product = paper != null && !InstrumentRef.of(paper).sameInstrument(InstrumentRef.of(instrument));
        TradingActions.tryOut(context, workspace, product ? paper : instrument, product ? null : listing,
                new TradingWorkbench.TryOutRequest(row.strategy().id(), null, null, years.value()));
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
        writing.forget();
        typed.stop();
        workbench.activePlanProperty().removeListener(planChanged);
        subscriptions.forEach(Subscription::close);
        reading.close();
        checking.close();
        detail.close();
    }
}
