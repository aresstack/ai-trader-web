package demo.ui.fx.trading;

import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.PastOfSecurity;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanAlarms;
import com.aresstack.aitrader.application.trading.plan.PlanBasis;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanHints;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.application.trading.plan.PlanMarks;
import com.aresstack.aitrader.application.trading.plan.PlanOutlook;
import com.aresstack.aitrader.application.trading.plan.PlanProduct;
import com.aresstack.aitrader.application.trading.plan.PlanProducts;
import com.aresstack.aitrader.application.trading.plan.PlanSizes;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.ui.ValueChip;
import demo.ui.fx.ui.WhenSeen;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * A trade from the idea to the number of pieces, in four steps on one page: why, at which prices, how much, with
 * what. Everything is filled in with something sensible from the start, so there is a complete plan as soon as the
 * idea is written down; what comes of it stands beside the steps all the time. The reasoning and the history are one
 * click away. Saving appends a version, earlier ones stay readable. Nothing here sends an order.
 *
 * <p>The title of the window names the share, or the product that is to be bought. Another one there brings the plan
 * about it. The other way round, a plan the user opens in this window or from another one takes the title along, and
 * with it the windows linked with this one; what is only looked at in the list of products does not.
 */
public final class TradePlanView extends BorderPane implements AutoCloseable {
    private static final String UNIT = "plan.risk-unit", PAGE = "plan.page";
    /** From this width on the summary stands beside the steps. */
    private static final double BESIDE = 860;
    private static final double SUMMARY = 264;
    /** Below this width the steps show only their number. */
    private static final double NARROW = 560;
    private static final java.time.Duration PATIENCE = java.time.Duration.ofSeconds(8);
    private static final Duration REFRESH = Duration.seconds(60);
    /** A price that moved less than this part of itself changes nothing about which product fits. */
    private static final double NOTICEABLE = 0.003;
    private static final int OTHER_PLANS = 12;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("d. MMMM, HH:mm", Locale.GERMANY);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final TradingDesk desk;
    private final TradingWorkbench workbench;
    private final WindowMemory memory;
    private final WindowMemory drafts;
    private final Async reading;
    private final Async refreshing;
    private final Async looking;
    private final Async naming;
    private final PlanEditor editor;
    private final PlanProducts products;
    private final PlanIdeaSources sources;
    private final UpcomingEvents events;

    private final ValueChip planChip = new ValueChip("Anderen Plan öffnen oder einen neuen beginnen");
    private final ValueChip stateChip = new ValueChip("Gilt die Idee noch?");
    private final Hyperlink back = new Hyperlink("Zurück zum aktuellen Stand");
    private final ProgressIndicator busy = new ProgressIndicator();
    private final PlanIdeaRow idea = new PlanIdeaRow();
    private final Label now = new Label();
    private final PlanPriceField entry = new PlanPriceField("plan-entry", "Einstieg", 0);
    private final PlanPriceField stop = new PlanPriceField("plan-stop", "Stopp", -1);
    private final PlanPriceField target = new PlanPriceField("plan-target", "Ziel", 1);
    private final PlanChart chart = new PlanChart("plan-chart");
    private final PlanSizeRow size;
    private final PlanProductsPane offered;
    private final PlanDetails details;
    private final PlanSummary summary = new PlanSummary();
    private final PlanDeeds deeds;
    private final List<PlanStep> steps;
    private final ScrollPane scroll;
    private final BorderPane body = new BorderPane();
    private final EmptyState empty = new EmptyState(Icons.TICKET, "Noch kein Wert gewählt.");
    /** Asks for the underlying of a product when nobody could tell it. */
    private final ProductView underlying;
    private Boolean beside;

    private final PauseTransition searchSoon = new PauseTransition(Duration.millis(500));
    private final PauseTransition keepSoon = new PauseTransition(Duration.millis(700));
    private final PauseTransition quiet = new PauseTransition(Duration.seconds(4));
    /** So long the plan before may stay on screen although the title names another security already. */
    private final PauseTransition slow = new PauseTransition(Duration.millis(300));
    private final Timeline prices = new Timeline(new KeyFrame(REFRESH, event -> refreshPrice()));
    private final List<AutoCloseable> subscriptions = new ArrayList<>();
    private final ChangeListener<TradingWorkbench.Asked<TradingWorkbench.PlanRequest>> planWanted = (observable, before, wish) -> asked(wish);
    private final ChangeListener<AccountPortfolio> depotChanged;
    private final WhenSeen writing = new WhenSeen(this, this::write);
    private final ChangeListener<AccountId> bankChanged = (observable, before, after) -> fill();

    /** What the title named last; the same once more changes nothing. */
    private Instrument told;
    /** So many times the window has just named another security itself; what it hears until that is done is older. */
    private int turns;
    private Wanted wanted;
    private PastOfSecurity past;
    private PlanProducts.Offer offer;
    private Subscription searching;
    private int round;
    /** Price of the share at the last search. */
    private BigDecimal searchedAt;
    /** A product nobody knows the underlying of, while the window waits for the user to name it. */
    private Instrument nameless;
    /** The report the idea came from, kept with a new plan. */
    private PlanObservation.Candidate trigger;
    private TradePlan.OpenedFrom from = TradePlan.OpenedFrom.OTHER;
    private boolean saving;
    private boolean closed;

    /**
     * What the window is to show.
     *
     * @param active the plan the trading windows work on right now
     * @param plan   exactly this one; {@code null} for the one that is about the instrument
     * @param fresh  whether a new plan is wanted although there is one
     * @param leads  whether the user has asked for the plan, so that the title follows it, and not for what the title names
     */
    private record Wanted(Instrument instrument, Listing listing, PlanId active, TradePlan plan, boolean fresh, TradingWorkbench.PlanRequest request, boolean leads) {
        static Wanted exactly(TradePlan plan) {
            return new Wanted(null, null, plan.id(), plan, false, null, true);
        }
    }

    /** Nobody could tell what moves this product, so there is nothing to plan with until somebody says it. */
    private static final class UnknownUnderlying extends IllegalStateException {
        private final transient Instrument product;

        UnknownUnderlying(Instrument product) {
            super("Worauf sich " + product.name() + " bezieht, ist noch nicht bekannt.");
            this.product = product;
        }
    }

    /** @param product what is to be bought because it was asked for; {@code null} to look for it */
    private record Loaded(PastOfSecurity past, PlanBasis basis, TradePlan plan, InstrumentRef product, DerivativeTerms terms) {
    }

    public TradePlanView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        desk = context.trading();
        workbench = TradingWorkbench.of(context);
        memory = workbench.windows();
        drafts = workbench.drafts();
        reading = new Async(context.worker());
        refreshing = new Async(context.worker());
        looking = new Async(context.worker());
        naming = new Async(context.worker());
        editor = new PlanEditor(desk.plans(), desk.environment().clock());
        products = new PlanProducts(desk, () -> context.research().findOr(FittingProducts.class, FittingProducts.none()), this::links, context.listingPreference());
        events = context.research().findOr(UpcomingEvents.class, UpcomingEvents.none());
        sources = new PlanIdeaSources(context, found -> idea.ideas(found.ideas(), found.further()));
        size = new PlanSizeRow(this::depot, memory.read(UNIT, PlanSizeRow.Unit.class).orElse(PlanSizeRow.Unit.EURO), chosen -> memory.keep(UNIT, chosen), this::openProfile);
        offered = new PlanProductsPane(context.research(), workspace);
        details = new PlanDetails(context, workbench, memory.read(PAGE, PlanDetails.Page.class).orElse(null), page -> memory.keep(PAGE, page));
        deeds = new PlanDeeds(context, workspace, editor, this::save, this::say);
        summary.actions(deeds.buttons());
        getStyleClass().add("trade-plan");
        setId("trade-plan");

        setTop(toolbar());
        now.setId("plan-now");
        now.setMinWidth(Region.USE_PREF_SIZE);
        now.setMinHeight(Ui.CONTROL_HEIGHT);
        Label current = new Label("Kurs jetzt");
        current.getStyleClass().add("muted");
        FlowPane row = new FlowPane(10, 4, new VBox(1, current, now), entry, stop, target);
        row.setAlignment(Pos.CENTER_LEFT);
        VBox priced = new VBox(6, row, chart);
        VBox.setVgrow(chart, Priority.ALWAYS);
        chart.setMinHeight(150);
        steps = List.of(new PlanStep(1, "Idee", idea), new PlanStep(2, "Kurse", priced), new PlanStep(3, "Stückzahl", size), new PlanStep(4, "Produkt", offered));
        VBox.setVgrow(steps.get(1), Priority.ALWAYS);
        VBox column = new VBox(10);
        column.getStyleClass().add("plan-steps");
        column.getChildren().addAll(steps);
        column.getChildren().add(details);
        scroll = TradingUi.scroll(column);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        body.setCenter(scroll);
        underlying = ProductView.of(context.research(), ProductView.Size.SMALL);
        underlying.setMaxWidth(420);
        empty.setId("plan-empty");
        empty.getChildren().add(underlying);
        setCenter(new StackPane(body, empty));
        show(false);
        widthProperty().addListener(observable -> turn());

        connect();
        subscriptions.add(desk.plans().onChange(changed -> Async.onFx(() -> planChanged(changed)))::close);
        subscriptions.add(events.onChange(() -> Async.onFx(this::fill)));
        subscriptions.add(Offline.follow(context.connection(), this::login));
        subscriptions.add(links().onChange(link -> Async.onFx(() -> {
            if (nameless != null && link.known() && InstrumentRef.of(link.instrument()).sameInstrument(InstrumentRef.of(nameless)) && wanted != null) load(wanted);
        }))::close);
        context.research().find(TraderProfiles.class).ifPresent(profiles -> subscriptions.add(profiles.onChange(profile -> Async.onFx(this::profileChanged))::close));
        depotChanged = (observable, before, after) -> size.depotChanged();
        if (context.accountOverview() != null) {
            context.accountOverview().portfolioProperty().addListener(depotChanged);
            context.accountOverview().bankAccountProperty().addListener(bankChanged);
        }
        context.research().find(PlanAlarms.class).ifPresent(alarms -> subscriptions.add(alarms.onChange(() -> Async.onFx(() -> {
            if (!closed && there()) deeds.show();
        }))::close));
        workbench.planAskedProperty().addListener(planWanted);
        prices.setCycleCount(Animation.INDEFINITE);
        prices.play();
        start();
    }

    /** What the user just asked for in another window comes before what the title names. */
    private void start() {
        TradingWorkbench.Asked<TradingWorkbench.PlanRequest> wish = workbench.planAskedProperty().get();
        if (wish != null && wish.desk().same(workspace)) asked(wish);
        else follow();
    }

    private Toolbar toolbar() {
        planChip.setId("plan-chip");
        planChip.setMenuSide(Side.BOTTOM);
        planChip.setItems(this::planMenu);
        stateChip.setId("plan-state-chip");
        stateChip.setMenuSide(Side.BOTTOM);
        stateChip.setItems(this::stateMenu);
        back.setId("plan-back");
        back.getStyleClass().add("quiet-link");
        back.setMinWidth(Region.USE_PREF_SIZE);
        back.setOnAction(event -> editor.plan().ifPresent(plan -> showVersion(plan.current())));
        busy.setId("plan-busy");
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        busy.setMinSize(14, 14);
        busy.setVisible(false);
        Toolbar bar = new Toolbar(planChip, stateChip, back, busy);
        bar.spacer();
        bar.getChildren().add(TradingUi.modeBadge(desk.mode()));
        return bar;
    }

    /** Every part tells the editor what was decided; {@link #changed} then shows what that means for the others. */
    private void connect() {
        idea.setOnTyped(text -> {
            editor.idea(text);
            changed(false);
        });
        idea.setOnTaken(this::takeIdea);
        idea.setOnTime(days -> {
            editor.holdingDays(days);
            changed(true);
        });
        entry.setOnEntered(price -> priced(editor.entry(price)));
        stop.setOnEntered(price -> priced(editor.stop(price)));
        target.setOnEntered(price -> priced(editor.target(price)));
        chart.setOnMoved((line, price) -> priced(switch (line) {
            case PlanChart.ENTRY -> editor.entry(price);
            case PlanChart.STOP -> editor.stop(price);
            default -> editor.target(price);
        }));
        chart.setLoading(() -> busy.isVisible() || offer != null && offer.searching());
        size.setOnRisk(amount -> {
            editor.risk(amount);
            changed(true);
        });
        size.setOnPieces(number -> {
            editor.pieces(number);
            changed(false);
        });
        offered.setOnKind(kind -> {
            editor.kind(kind);
            offer = null;
            offered.clear();
            changed(true);
        });
        offered.setOnChosen(product -> {
            editor.choose(product);
            changed(false);
        });
        offered.setOnPicked(product -> turnTo(product.product(), () -> say(product.name() + " ist bei deiner Bank gerade nicht zu finden.", true)));
        InstrumentDrag.target(offered, this::dropped);
        details.setOnReasoning(written -> {
            editor.reasoning(written);
            changed(false);
        });
        details.setOnSource((text, published) -> {
            editor.source(text, published);
            changed(false);
        });
        details.setOnBuySignal(strategy -> {
            editor.entryRule(strategy);
            changed(false);
        });
        details.setOnSaleSignals(strategies -> {
            editor.exitRules(strategies);
            changed(false);
        });
        details.setOnVersion(this::showVersion);
        details.setOnOpened(() -> javafx.application.Platform.runLater(this::revealDetails));
        details.sale().setOnTicket(this::prepareSale);
        details.amount().setOnTake(number -> {
            editor.pieces(number);
            changed(false);
        });
        summary.save().setOnAction(event -> save());
        searchSoon.setOnFinished(event -> search());
        keepSoon.setOnFinished(event -> keep());
        quiet.setOnFinished(event -> summary.say("", false));
        slow.setOnFinished(event -> loading());
    }

    // ---- what the window is about ----

    /** Whether a plan is on screen, and not only the words why there is none or that it is being read. */
    private boolean there() {
        return body.isVisible();
    }

    /** The plan on screen; empty while a new one has not been saved. */
    public Optional<TradePlan> plan() {
        return there() ? editor.plan() : Optional.empty();
    }

    /** What belongs into the menu of the window. */
    public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        items.add(offered.columns().menu());
        if (context.research().find(TraderProfiles.class).isPresent()) items.add(TraderProfilePane.menuItem(context.research(), this));
        return items;
    }

    /** The prices in the chart, for an advisor. */
    Presentable presentable() {
        return chart.presentation();
    }

    public ExitPlanView exitPlan() {
        return details.sale();
    }

    public PlanObservationsView observations() {
        return details.observations();
    }

    PlanDetails details() {
        return details;
    }

    PlanChart chart() {
        return chart;
    }

    PlanEditor editor() {
        return editor;
    }

    /**
     * The title names a security: the plan that is about it already, otherwise a new one. The plan on screen stays when
     * it is about that share or buys that product, and the same security once more changes nothing.
     *
     * @param selected {@code null} while the title names none
     */
    public void showInstrument(Instrument selected, Listing listing) {
        if (turns > 0) return;
        boolean again = selected != null && selected.sameAs(told);
        told = selected;
        if (selected == null) {
            nothing();
            return;
        }
        if (again && (there() || busy.isVisible() || nameless != null)) return;
        if (about(selected)) decide(selected);
        else load(new Wanted(selected, listing, workbench.activePlanProperty().get(), null, false, null, false));
    }

    /** What the title names at this moment; before the login the security it waits for. */
    private Optional<Selection> named() {
        return workspace.shown();
    }

    private void follow() {
        Selection named = named().orElse(null);
        showInstrument(named == null ? null : named.instrument(), named == null ? null : named.listing());
    }

    /** Whether the plan on screen is about the security: its share, or the product it buys. */
    private boolean about(Instrument security) {
        if (!there() || busy.isVisible()) return false;
        InstrumentRef asked = InstrumentRef.of(security);
        return asked.sameInstrument(InstrumentRef.of(editor.basis().share()))
                || editor.named().or(() -> editor.product().map(PlanProduct::product)).filter(asked::sameInstrument).isPresent();
    }

    /** The user has chosen the product in another window that the plan has only proposed so far; that decides it. */
    private void decide(Instrument security) {
        if (editor.readOnly() || editor.named().isPresent() || editor.basis().share().sameAs(security)) return;
        editor.product().ifPresent(proposed -> {
            editor.choose(proposed);
            changed(false);
        });
    }

    /** The user opens exactly this plan. */
    private void open(TradePlan plan) {
        load(Wanted.exactly(plan));
    }

    /** Another window wants to plan for a security, or to have a plan opened that is there already. */
    private void asked(TradingWorkbench.Asked<TradingWorkbench.PlanRequest> wish) {
        // Every perspective has a trade plan of its own; it is meant for the one the user has asked in.
        if (wish == null || !wish.desk().same(workspace)) return;
        workbench.planAskedProperty().set(null);
        told = named().map(Selection::instrument).orElse(null);
        TradingWorkbench.PlanRequest request = wish.request();
        if (request.plan() == null) take(request);
        else if (busy.isVisible() || plan().filter(shown -> shown.id().equals(request.plan())).isEmpty()) {
            desk.plans().plan(request.plan()).ifPresentOrElse(this::open, this::follow);
        }
    }

    /** If the security is the one on screen, what the other window brings joins what is here. */
    private void take(TradingWorkbench.PlanRequest request) {
        Instrument security = request.instrument();
        boolean here = there() && !busy.isVisible() && !editor.readOnly() && request.product() != null && editor.basis().share().sameAs(security);
        if (!here) {
            boolean said = told != null && (told.sameAs(security) || InstrumentRef.of(told).sameInstrument(request.product()));
            // The title names it at once; without its venue it is not known well enough for that.
            if (!said && request.listing() != null) turnTo(security, request.listing());
            load(new Wanted(security, request.listing(), workbench.activePlanProperty().get(), null, false, request, true));
            return;
        }
        boolean fits = join(request);
        if (request.terms() != null) chooseProduct(request.product(), request.terms());
        else {
            lookUp(ProductLinks.instrument(request.product()), request.product());
            changed(true);
        }
        if (!fits) say(OTHER_CURRENCY, true);
    }

    // ---- the title goes along ----

    /**
     * After the user has opened another plan or put another product into this one: where the title names neither the
     * share nor the product, it goes to one of them.
     */
    private void name() {
        naming.invalidate();
        told = named().map(Selection::instrument).orElse(null);
        // While another plan is being read this one is on its way out, whatever has been dropped on it before.
        if (!there() || busy.isVisible() || told != null && about(told)) return;
        // Who has a product in all windows gets the one of this plan.
        InstrumentRef product = told != null && links().find(told).product() ? editor.named().orElse(null) : null;
        PlanBasis basis = editor.basis();
        if (product == null) turnTo(basis.share(), basis.listing());
        else turnTo(product, () -> turnTo(basis.share(), basis.listing()));
    }

    /** @param unknown what to do when the bank does not know the product */
    private void turnTo(InstrumentRef product, Runnable unknown) {
        Instrument share = editor.basis().share();
        DerivativeTerms terms = editor.product().filter(chosen -> chosen.real() && chosen.product().sameInstrument(product)).map(PlanProduct::terms).orElse(null);
        naming.run(() -> PlanDeeds.atTheBank(context, product, share, terms), found -> found.ifPresentOrElse(paper -> turnTo(paper, null), unknown), failure -> unknown.run());
    }

    /** The title names another security from now on, and with it the windows linked with this one. */
    private void turnTo(Instrument security, Listing listing) {
        // In a perspective that is not in front nobody has asked for anything, and the one in front would hear it.
        if (!context.research().find(ActiveDesk.class).map(ActiveDesk::get).map(workspace::same).orElse(true)) return;
        turns++;
        workspace.turnTo(security, listing).whenComplete((result, failure) -> Platform.runLater(() -> {
            turns--;
            // What the user has asked this window for since then is newer than what the title says.
            if (closed || turns > 0 || busy.isVisible() && wanted.leads()) return;
            follow();
            // The title goes on naming the other one; the plan stays all the same, because the user has asked for it.
            if (result != null && !result.ok() && told != null && there() && !busy.isVisible() && !about(told)) say(result.message(), true);
        }));
    }

    /** @return false when the prices it brings are in another currency than the plan */
    private boolean join(TradingWorkbench.PlanRequest request) {
        boolean fits = true;
        if (request.product() != null) from = TradePlan.OpenedFrom.FINDER;
        if (request.idea() != null) {
            // An idea that was written down already is not replaced by a headline.
            if (editor.idea().isBlank()) taken(request.idea());
            else if (request.idea().entry() != null) editor.follow(request.idea());
            PlanIdea.Prices drawn = request.idea().kind() == PlanIdea.Kind.COURSE ? request.idea().prices() : null;
            // The user has drawn these prices, so they count in a plan that has others as well.
            fits = drawn == null || editor.prices(drawn);
            if (drawn != null && fits && request.idea().days() > 0) editor.holdingDays(request.idea().days());
        }
        if (request.exit() != null) {
            List<StrategySpec> exits = new ArrayList<>(editor.exitRules());
            exits.removeIf(rule -> rule.strategyId().equals(request.exit().strategyId()));
            exits.add(request.exit());
            editor.exitRules(exits);
        }
        return fits;
    }

    private static final String OTHER_CURRENCY = "Dieser Plan rechnet in einer anderen Währung als der Chart. Er behält seine Kurse.";

    private ProductLinks links() {
        return context.research().findOr(ProductLinks.class, ProductLinks.none());
    }

    private TraderProfile profile() {
        return context.research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard);
    }

    /** What the chosen depot is worth in euro; empty while nobody knows. */
    private Optional<Money> depot() {
        AccountPortfolio portfolio = context.accountOverview() == null ? null : context.accountOverview().portfolioProperty().get();
        if (portfolio == null || portfolio.netValue() == null) return Optional.empty();
        String currency = portfolio.currency();
        return currency == null || currency.isBlank() || currency.equalsIgnoreCase(TraderProfile.CURRENCY) ? Optional.of(new Money(portfolio.netValue(), TraderProfile.CURRENCY))
                : Optional.empty();
    }

    private void openProfile(Node anchor) {
        context.research().find(TraderProfiles.class).ifPresent(profiles -> TraderProfilePane.open(anchor, profiles));
    }

    // ---- reading ----

    private void load(Wanted next) {
        leave();
        wanted = next;
        Loaded known = known(next);
        if (known != null) {
            show(next, known);
            return;
        }
        busy.setVisible(true);
        if (there()) slow.playFromStart();
        else loading();
        boolean offline = Offline.is(context.connection());
        reading.run(() -> read(next), loaded -> {
            show(next, loaded);
            if (offline) login();
        }, failure -> {
            failed(next, failure);
            if (offline) login();
        });
    }

    /** What goes with the plan on screen ends, because another one comes. */
    private void leave() {
        reading.invalidate();
        naming.invalidate();
        nameless = null;
        underlying.show(null);
        searchSoon.stop();
        stopSearching();
        sources.nothing();
    }

    /** The plan on screen is not the one the title names, so it does not stay there while the other one is read. */
    private void loading() {
        show(false);
        empty.action(null, null).loading("Kurse werden gelesen …");
    }

    /** The title names no security. */
    private void nothing() {
        leave();
        slow.stop();
        wanted = null;
        busy.setVisible(false);
        show(false);
        empty.show(Icons.TICKET, "Noch kein Wert gewählt.").action(null, null);
    }

    /** Another plan about the share whose prices are here, or another product on it; null where something has to be read. */
    private Loaded known(Wanted next) {
        if (past == null || next.request() != null || next.fresh()) return null;
        PlanBasis basis = editor.basis();
        TradePlan plan = next.plan();
        InstrumentRef product = null;
        DerivativeTerms terms = null;
        if (plan == null) {
            ProductLink link = links().find(next.instrument());
            if (!link.known() || link.terms().isEmpty() || !link.subject().sameAs(basis.share())) return null;
            product = InstrumentRef.of(next.instrument());
            terms = link.terms().get();
            plan = kept(basis.share(), product, next.active()).orElse(null);
        }
        return plan == null || about(plan, basis.share()) && sameVenue(plan) ? new Loaded(past, basis, plan, product, terms) : null;
    }

    /** What could not be read while nobody was logged in is read as soon as somebody is; what was entered stays. */
    private void login() {
        if (closed || wanted == null || busy.isVisible()) return;
        PlanBasis basis = there() ? editor.basis() : null;
        if (basis != null && !basis.candles().isEmpty() && basis.price() != null) return;
        if (Offline.is(context.connection())) {
            if (basis == null && nameless == null) signedOut();
            return;
        }
        past = null;
        load(basis == null ? wanted : new Wanted(basis.share(), basis.listing(), null, editor.plan().orElse(null), editor.plan().isEmpty(), null, wanted.leads()));
        // It is the same plan, only with prices.
        slow.stop();
    }

    private void signedOut() {
        Offline.show(empty, context.connection(), "Kurse für den Plan");
    }

    private boolean sameVenue(TradePlan plan) {
        return plan.current().levels().map(levels -> levels.listingId().equals(editor.basis().listing().exchangeId())).orElse(true);
    }

    /** Blocking. */
    private Loaded read(Wanted next) {
        TradingWorkbench.PlanRequest request = next.request();
        InstrumentRef product = request == null ? null : request.product();
        DerivativeTerms terms = request == null ? null : request.terms();
        TradePlan plan = next.plan();
        Instrument share = next.instrument();
        Listing venue = next.listing();
        if (plan == null) {
            ProductLink link = links().await(share, PATIENCE);
            if (link.product()) {
                if (!link.known()) throw new UnknownUnderlying(link.instrument());
                if (product == null) product = InstrumentRef.of(share);
                if (terms == null) terms = link.terms().orElse(null);
                venue = link.listing().orElse(null);
                share = link.subject();
            }
            if (!next.fresh()) plan = kept(share, product, next.active()).orElse(null);
        }
        if (product != null && terms == null) terms = links().await(ProductLinks.instrument(product), PATIENCE).terms().orElse(null);
        if (plan != null) {
            InstrumentRef about = plan.underlyingInstrument();
            if (share == null || !InstrumentRef.of(share).sameInstrument(about)) {
                share = desk.data().instrument(about).orElseGet(() -> ProductLinks.instrument(about));
                venue = null;
            }
            List<Listing> venues = desk.data().listings(about);
            venue = plan.current().levels().flatMap(levels -> PlanSizes.venue(venues, levels)).orElse(venue);
        }
        if (venue == null) venue = context.listingPreference().choose(share, desk.data().listings(InstrumentRef.of(share))).orElse(null);
        PastOfSecurity read = PlanBasis.past(desk, share, venue, context.research().find(DailyHistory.class).orElse(null));
        return new Loaded(read, PlanBasis.of(desk, read), plan, product, terms);
    }

    /** With a product the plan that buys it, without one the plan in work, else the newest that still counts. */
    private Optional<TradePlan> kept(Instrument share, InstrumentRef product, PlanId active) {
        List<TradePlan> plans = plansNewestFirst().stream().filter(plan -> about(plan, share) && plan.current().state() != ThesisState.CLOSED).toList();
        if (product != null) {
            return plans.stream().filter(plan -> plan.current().product().map(product::sameInstrument).orElse(false)).findFirst();
        }
        return plans.stream().filter(plan -> plan.id().equals(active)).findFirst()
                .or(() -> plans.stream().filter(plan -> plan.current().state() == ThesisState.ACTIVE).findFirst());
    }

    private static boolean about(TradePlan plan, Instrument share) {
        return plan.underlyingInstrument().sameInstrument(InstrumentRef.of(share));
    }

    private List<TradePlan> plansNewestFirst() {
        return desk.plans().plans().stream().sorted(Comparator.comparing((TradePlan plan) -> plan.current().createdAt()).reversed()).toList();
    }

    private void show(Wanted next, Loaded loaded) {
        slow.stop();
        // Whoever went on typing while the other one was read finds it again.
        keep();
        busy.setVisible(false);
        past = loaded.past();
        offer = null;
        trigger = null;
        from = TradePlan.OpenedFrom.OTHER;
        summary.say("", false);
        // Somebody may have written another version while the prices were read.
        TradePlan plan = loaded.plan() == null ? null : desk.plans().plan(loaded.plan().id()).orElse(loaded.plan());
        if (plan == null) editor.begin(loaded.basis(), profile());
        else editor.open(loaded.basis(), profile(), plan);
        drafts.read(draftKey(), PlanEditor.Entries.class).ifPresent(entries -> {
            if (!editor.enter(entries)) drafts.keep(draftKey(), null);
        });
        boolean fits = next.request() == null || join(next.request());
        if (loaded.product() != null) editor.buy(loaded.product(), loaded.terms());
        workbench.activePlanProperty().set(editor.plan().map(TradePlan::id).orElse(null));
        chart.course(loaded.basis());
        chart.placeholder(!loaded.basis().candles().isEmpty() ? "" : Offline.is(context.connection()) ? Offline.after("Tageskurse") : "Keine Tageskurse");
        offered.clear();
        show(true);
        fill();
        sources.about(loaded.basis(), loaded.past());
        events.prepare(loaded.basis().share());
        search();
        if (next.leads()) name();
        if (!fits) say(OTHER_CURRENCY, true);
    }

    private void failed(Wanted next, Throwable failure) {
        slow.stop();
        busy.setVisible(false);
        show(false);
        if (failure instanceof UnknownUnderlying unknown) {
            // The user names it right here; as soon as it is known the plan goes on by itself.
            nameless = unknown.product;
            underlying.show(nameless);
            empty.show(Icons.SEARCH, failure.getMessage()).action(null, null);
            return;
        }
        if (Offline.is(context.connection())) signedOut();
        else empty.show(Icons.ALERT, failure.getMessage() == null ? "Die Kurse konnten nicht gelesen werden." : failure.getMessage()).action("Erneut versuchen", () -> load(next));
    }

    /** Whether there is something to plan with; otherwise a sentence says why not. */
    private void show(boolean there) {
        if (!there) keep();
        body.setVisible(there);
        empty.setVisible(!there);
        planChip.setDisable(!there && desk.plans().plans().isEmpty());
        if (!there) {
            planChip.setValue("Neuer Plan");
            for (Node node : List.of(stateChip, back)) {
                node.setVisible(false);
                node.setManaged(false);
            }
        }
    }

    private void refreshPrice() {
        if (closed || !there() || busy.isVisible() || getScene() == null || getScene().getWindow() == null || !getScene().getWindow().isShowing()) return;
        PlanBasis before = editor.basis();
        refreshing.run(() -> before.now(desk), latest -> {
            if (latest == before || editor.basis() != before) return;
            editor.refresh(latest, profile());
            chart.course(latest);
            fill();
            if (searchedAt == null || latest.price() == null || Math.abs(latest.price().doubleValue() / searchedAt.doubleValue() - 1) > NOTICEABLE) search();
        }, failure -> { });
    }

    private void profileChanged() {
        if (closed || !there()) return;
        editor.refresh(editor.basis(), profile());
        fill();
        search();
    }

    // ---- which product fits ----

    private void stopSearching() {
        round++;
        if (searching != null) searching.close();
        searching = null;
    }

    private void search() {
        searchSoon.stop();
        stopSearching();
        Optional<PlanProducts.Wish> wish = editor.wish();
        if (closed || wish.isEmpty()) {
            offer = null;
            fill();
            return;
        }
        int mine = round;
        searchedAt = editor.basis().price();
        searching = products.find(wish.get(), found -> Async.onFx(() -> {
            if (closed || mine != round) return;
            offer = found;
            editor.offer(found);
            fill();
        }));
    }

    /** A product was put onto the plan. */
    private void dropped(InstrumentTransfer transfer) {
        InstrumentRef product = transfer.resolved() ? InstrumentRef.of(transfer.instrument()) : InstrumentRef.ofWkn(transfer.instrumentId(), transfer.label());
        lookUp(transfer.resolved() ? transfer.instrument() : ProductLinks.instrument(product), product);
    }

    /** It is taken when it is about the same share. */
    private void lookUp(Instrument asProduct, InstrumentRef product) {
        if (!there() || editor.readOnly()) return;
        Instrument share = editor.basis().share();
        InstrumentRef about = InstrumentRef.of(share);
        if (product.sameInstrument(about)) {
            chooseProduct(product, null);
            return;
        }
        looking.run(() -> links().await(asProduct, PATIENCE), link -> {
            if (!there() || !editor.basis().share().equals(share)) return;
            if (!link.product()) say(product.label() + " ist kein Papier auf " + share.name() + ".", true);
            else if (link.known() && !InstrumentRef.of(link.subject()).sameInstrument(about)) say(product.label() + " bezieht sich auf " + link.subject().name() + ".", true);
            else chooseProduct(product, link.terms().orElse(null));
        }, failure -> say("Über " + product.label() + " war nichts zu erfahren.", true));
    }

    /** Buy exactly this one. */
    public void chooseProduct(InstrumentRef product, DerivativeTerms terms) {
        if (!there() || editor.readOnly()) return;
        editor.buy(product, terms);
        changed(true);
        name();
    }

    // ---- what the user decides ----

    private void takeIdea(PlanIdea chosen) {
        taken(chosen);
        changed(true);
    }

    private void taken(PlanIdea chosen) {
        editor.take(chosen);
        trigger = null;
        if (chosen.kind() == PlanIdea.Kind.NEWS) {
            from = TradePlan.OpenedFrom.NEWS;
            trigger = new PlanObservation.Candidate(PlanObservation.Kind.NEWS, "news:" + Integer.toHexString((chosen.text() + "|" + chosen.at()).hashCode()), chosen.text(),
                    chosen.source(), chosen.at(), "", "");
        }
    }

    /** A refused price goes back to where it was, and a sentence says why. */
    private Optional<String> priced(Optional<String> refused) {
        if (refused.isPresent()) {
            say(refused.get(), true);
            fill();
        } else {
            changed(true);
        }
        return refused;
    }

    /** @param search whether another product may fit now */
    private void changed(boolean search) {
        if (!there()) return;
        if (!summary.said().isEmpty()) summary.say("", false);
        fill();
        keepSoon.playFromStart();
        if (search) searchSoon.playFromStart();
    }

    private void say(String text, boolean problem) {
        summary.say(text, problem);
        quiet.playFromStart();
    }

    /** @return whether the plan is kept as it stands on screen */
    private boolean save() {
        if (!there()) return false;
        if (!editor.changed()) return editor.plan().isPresent();
        Optional<String> missing = editor.missing();
        if (missing.isPresent()) {
            if (editor.idea().isBlank()) idea.focusSentence();
            say(missing.get(), true);
            return false;
        }
        boolean done = false;
        boolean first = editor.plan().isEmpty();
        String key = draftKey();
        saving = true;
        try {
            TradePlan kept = editor.save(from);
            keepSoon.stop();
            drafts.keep(key, null);
            if (first) details.observations().planCreated(kept, editor.basis().share(), trigger);
            trigger = null;
            workbench.activePlanProperty().set(kept.id());
            // The button itself says that it is saved.
            say("", false);
            done = true;
        } catch (RuntimeException failure) {
            say(failure.getMessage() == null ? "Der Plan konnte nicht gespeichert werden." : failure.getMessage(), true);
        } finally {
            saving = false;
        }
        fill();
        return done;
    }

    // ---- entries that are not saved yet ----

    private String draftKey() {
        return editor.plan().map(plan -> "plan:" + plan.id().value()).orElseGet(() -> "new:" + InstrumentRef.of(editor.basis().share()).key());
    }

    private void keep() {
        boolean waiting = keepSoon.getStatus() == Animation.Status.RUNNING;
        keepSoon.stop();
        if (!there() || editor.readOnly() || !waiting && editor.entries().isEmpty()) return;
        drafts.keep(draftKey(), editor.entries().orElse(null));
    }

    private MenuItem discard() {
        MenuItem item = new MenuItem("Eingaben verwerfen");
        item.setId("plan-discard");
        item.setDisable(!there() || editor.entries().isEmpty());
        item.setOnAction(event -> {
            keepSoon.stop();
            drafts.keep(draftKey(), null);
            trigger = null;
            Optional<TradePlan> plan = editor.plan();
            if (plan.isPresent()) editor.open(editor.basis(), profile(), plan.get());
            else editor.begin(editor.basis(), profile());
            fill();
            search();
        });
        return item;
    }

    /** Another window, an advisor or this one has kept a new version. */
    private void planChanged(TradePlan changed) {
        if (closed || saving || !there()) return;
        if (editor.plan().isEmpty()) {
            // An advisor has just written the plan for this security: it takes the place of the proposals, never of the user's own entries.
            if (changed.versions().size() > 1 || !about(changed, editor.basis().share())) return;
            if (editor.touched()) say("Zu diesem Wert wurde gerade ein Plan angelegt. Du findest ihn oben in der Auswahl.", false);
            else open(changed);
            return;
        }
        if (!editor.plan().get().id().equals(changed.id())) return;
        boolean older = editor.readOnly() && editor.version().map(PlanVersion::state).orElse(null) != ThesisState.CLOSED;
        // Whoever reads an earlier version goes on reading it.
        if (older) editor.show(editor.basis(), profile(), changed, editor.version().orElseThrow());
        else editor.follow(changed);
        fill();
        search();
    }

    // ---- versions and state ----

    private void showVersion(PlanVersion version) {
        TradePlan plan = editor.plan().orElse(null);
        if (plan == null) return;
        keep();
        editor.show(editor.basis(), profile(), plan, version);
        if (!editor.readOnly()) drafts.read(draftKey(), PlanEditor.Entries.class).ifPresent(editor::enter);
        offer = null;
        offered.clear();
        fill();
        search();
    }

    private void changeState(ThesisState state) {
        TradePlan plan = editor.plan().orElse(null);
        if (plan == null) return;
        try {
            desk.plans().revise(plan.id(), PlanChange.state(state), switch (state) {
                case ACTIVE -> "Die Idee gilt wieder";
                case REFUTED -> "Die Idee ist widerlegt";
                case EXPIRED -> "Die Zeit ist abgelaufen";
                case CLOSED -> "Plan abgeschlossen";
            });
        } catch (RuntimeException failure) {
            say(failure.getMessage() == null ? "Das ließ sich nicht ändern." : failure.getMessage(), true);
        }
    }

    private static String label(ThesisState state) {
        return switch (state) {
            case ACTIVE -> "aktiv";
            case REFUTED -> "Idee widerlegt";
            case EXPIRED -> "Zeit abgelaufen";
            case CLOSED -> "abgeschlossen";
        };
    }

    private List<MenuItem> stateMenu() {
        List<MenuItem> items = new ArrayList<>();
        ThesisState current = editor.plan().map(plan -> plan.current().state()).orElse(null);
        if (current == null) return items;
        for (ThesisState state : ThesisState.values()) {
            if (state == current) continue;
            MenuItem item = new MenuItem(switch (state) {
                case ACTIVE -> "Idee gilt wieder";
                case REFUTED -> "Idee ist widerlegt";
                case EXPIRED -> "Zeit ist abgelaufen";
                case CLOSED -> "Plan abschließen";
            });
            item.setId("plan-state-" + state.name().toLowerCase(Locale.ROOT));
            item.setOnAction(event -> changeState(state));
            items.add(item);
        }
        return items;
    }

    /** The entries of the plan selector, as its menu shows them. */
    public List<MenuItem> planEntries() {
        return planMenu();
    }

    private List<MenuItem> planMenu() {
        List<MenuItem> items = new ArrayList<>();
        Instrument share = there() ? editor.basis().share() : null;
        MenuItem fresh = new MenuItem(share == null ? "Neuer Plan" : "Neuer Plan für " + share.name());
        fresh.setId("plan-new");
        fresh.setMnemonicParsing(false);
        fresh.setDisable(share == null || editor.plan().isEmpty());
        fresh.setOnAction(event -> {
            leave();
            wanted = new Wanted(share, null, null, null, true, null, true);
            show(wanted, new Loaded(past, editor.basis(), null, null, null));
        });
        items.add(fresh);
        List<TradePlan> plans = plansNewestFirst(), own = plans.stream().filter(plan -> share != null && about(plan, share)).toList();
        if (!own.isEmpty()) items.add(new SeparatorMenuItem());
        own.forEach(plan -> items.add(item(plan, "Plan vom " + day(plan.versions().get(0).createdAt()))));
        List<TradePlan> others = plans.stream().filter(plan -> !own.contains(plan)).limit(OTHER_PLANS).toList();
        if (!others.isEmpty()) items.add(new SeparatorMenuItem());
        others.forEach(plan -> items.add(item(plan, plan.underlyingInstrument().label() + ", " + day(plan.versions().get(0).createdAt()))));
        items.add(new SeparatorMenuItem());
        items.add(discard());
        return items;
    }

    private MenuItem item(TradePlan plan, String name) {
        String sentence = plan.current().thesis().event().strip().replaceAll("\\s+", " ");
        ThesisState state = plan.current().state();
        MenuItem item = new MenuItem(name + (state == ThesisState.ACTIVE ? "" : " (" + label(state) + ")") + ": " + (sentence.length() > 60 ? sentence.substring(0, 58) + " …" : sentence));
        item.setMnemonicParsing(false);
        item.setOnAction(event -> open(plan));
        return item;
    }

    /** Brings the opened page into sight: all of it, or as much as there is room for below its word. */
    private void revealDetails() {
        if (closed || !(scroll.getContent() instanceof Region column)) return;
        // The page came a moment ago; what the column is high with it shows only after a layout.
        scroll.applyCss();
        scroll.layout();
        double hidden = column.getHeight() - scroll.getViewportBounds().getHeight();
        if (hidden > 0) scroll.setVvalue(scroll.getVmax() * Math.min(1, details.getBoundsInParent().getMinY() / hidden));
    }

    private static String day(Instant at) {
        return DAY.format(at.atZone(ZoneId.systemDefault()));
    }

    // ---- what is on screen ----

    /** After every change; while the window is out of sight it is written once, when it comes back. */
    private void fill() {
        writing.run();
    }

    /** Everything from the editor; it only sets what differs. */
    private void write() {
        if (closed || !there()) return;
        PlanBasis basis = editor.basis();
        String unit = basis.currency();
        PlanMarks marks = editor.marks();
        BigDecimal in = editor.entry(), out = editor.stop(), goal = editor.target();
        boolean usable = !editor.readOnly() && !editor.falling();
        idea.show(editor);
        now.setText(basis.price() == null ? "unbekannt" : (TradingText.price(basis.price()) + " " + TradingText.symbol(unit)).strip());
        entry.show(in, editor.ownEntry(), in, basis.price() == null ? List.of() : marks.entries(basis.price()), unit);
        stop.show(out, editor.ownStop(), in, in == null ? List.of() : marks.stops(in), unit);
        target.show(goal, editor.ownTarget(), in, in == null ? List.of() : marks.targets(in, out), unit);
        for (PlanPriceField field : List.of(entry, stop, target)) field.usable(usable);
        Optional<PlanOutlook> outlook = editor.outlook();
        Optional<PlanLevels> levels = editor.prices();
        chart.prices(levels.orElse(null), outlook.flatMap(PlanOutlook::breakEven).orElse(null), editor.holdingDays(), usable);
        size.show(editor);
        offered.show(editor, offer);
        List<UpcomingEvent> coming = events.warnings(basis.share(), basis.today(), editor.until());
        summary.show(editor, editor.readOnly() ? List.of() : PlanHints.of(editor, coming));
        details.show(editor);

        boolean[] done = {!editor.idea().isBlank(), levels.isPresent(), outlook.filter(found -> !found.none()).isPresent(),
                editor.named().isPresent() || editor.product().filter(product -> product.real()).isPresent()};
        int open = 0;
        while (open < done.length && done[open]) open++;
        for (int i = 0; i < done.length; i++) steps.get(i).show(done[i], i == open);

        PlanVersion version = editor.version().orElse(null);
        boolean earlier = editor.plan().map(plan -> plan.current().number() != version.number()).orElse(false);
        planChip.setValue(version == null ? "Neuer Plan" : earlier ? "Stand vom " + STAMP.format(version.createdAt().atZone(ZoneId.systemDefault()))
                : "Plan vom " + day(editor.plan().orElseThrow().versions().get(0).createdAt()));
        stateChip.setVisible(version != null && !earlier);
        stateChip.setManaged(version != null && !earlier);
        if (version != null) stateChip.setValue(label(version.state()));
        back.setVisible(earlier);
        back.setManaged(earlier);
        boolean changed = editor.changed();
        summary.save().setText(changed ? "Speichern" : "Gespeichert");
        summary.save().setDisable(!changed);
        summary.save().setVisible(!editor.readOnly());
        deeds.show();
        turn();
    }

    private void turn() {
        double width = getWidth();
        if (width <= 0) return;
        steps.forEach(step -> step.narrow(width < NARROW));
        boolean side = width >= BESIDE;
        deeds.words(side || summary.room(width) >= PlanDeeds.WORDS);
        if (beside != null && beside == side) return;
        beside = side;
        body.setRight(null);
        body.setBottom(null);
        summary.arrange(side);
        summary.setPrefWidth(side ? SUMMARY : Region.USE_COMPUTED_SIZE);
        summary.setMinWidth(side ? SUMMARY : 0);
        summary.setMaxWidth(side ? SUMMARY : Double.MAX_VALUE);
        if (side) body.setRight(summary);
        else body.setBottom(summary);
    }

    // ---- selling in parts ----

    /** Fill the order ticket with a planned sale. Nothing is sent; the user decides there. */
    private void prepareSale(ExitPlanView.TicketRequest request) {
        String product = details.instrumentId().orElse("");
        if (product.isEmpty()) {
            say("Das Papier ist bei deiner Bank nicht gefunden, deshalb lässt sich die Order nicht vorbereiten.", true);
            return;
        }
        workspace.execute(WorkspaceCommand.PrepareOrder.byId(product).with(OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, request.quantity(), request.limit()));
    }

    @Override public void close() {
        if (closed) return;
        keep();
        closed = true;
        writing.forget();
        prices.stop();
        searchSoon.stop();
        keepSoon.stop();
        quiet.stop();
        slow.stop();
        stopSearching();
        workbench.planAskedProperty().removeListener(planWanted);
        if (context.accountOverview() != null) {
            context.accountOverview().portfolioProperty().removeListener(depotChanged);
            context.accountOverview().bankAccountProperty().removeListener(bankChanged);
        }
        for (AutoCloseable subscription : subscriptions) {
            try {
                subscription.close();
            } catch (Exception gone) {
                // Closing is best effort.
            }
        }
        reading.close();
        refreshing.close();
        looking.close();
        naming.close();
        deeds.close();
        sources.close();
        chart.close();
        details.close();
        underlying.close();
    }
}
