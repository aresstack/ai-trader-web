package demo.ui.fx.trading;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.derivative.UnderlyingLink;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.MenuItem;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the other windows (finder, depot, chart, news) hand over to the trading system. Nothing
 * here sends an order, and nothing is saved: the plan shows it, the user decides.
 */
public final class TradingActions {
    /** Place of the trading windows in the common menu, among the entries that open windows. */
    private static final int ORDER = 300;
    /** Buying and selling comes before everything else a security offers. */
    private static final int TICKET = 100;
    /** After buying it for practice, before its alarms. */
    private static final int HELD = 130;

    private TradingActions() {
    }

    /**
     * "Order", "Position überwachen", "Handelsplan" and "Strategien prüfen" in the right-click menu of every security.
     *
     * @param workspace the desk in front at the moment of the click
     */
    public static void install(DesktopContext context, Supplier<FxWorkspace> workspace) {
        InstrumentActions actions = context.research().find(InstrumentActions.class).orElse(null);
        if (actions == null) return;
        actions.register("order", TICKET, target -> ticket(target, workspace));
        actions.register("position", HELD, target -> target.from() == PanelKind.POSITIONS ? List.of() : held(context, target.instrument()).map(key -> {
            MenuItem watch = new MenuItem("Position überwachen");
            watch.setId("position-watch");
            watch.setOnAction(action -> position(context, key).run());
            return List.of(watch);
        }).orElse(List.of()));
        actions.register("trading", ORDER, target -> {
            MenuItem plan = new MenuItem("Handelsplan");
            plan.setOnAction(action -> planFor(context, workspace.get(), target.instrument(), target.listing(), "", "", null));
            MenuItem strategies = new MenuItem("Strategien prüfen");
            strategies.setOnAction(action -> checkStrategies(workspace.get(), target.instrument(), target.listing()));
            return List.of(plan, strategies);
        });
    }

    /** The position in this security, in the account that is chosen now; empty when nothing of it is held there. */
    private static Optional<String> held(DesktopContext context, Instrument instrument) {
        AccountPortfolio depot = context.accountOverview().portfolioProperty().get();
        AccountId account = context.accountOverview().selectedProperty().get();
        if (depot == null || account == null) return Optional.empty();
        return depot.positions().stream().filter(one -> one.quantity() != null && one.quantity().signum() > 0 && instrument.id().equals(one.instrumentId()))
                .findFirst().map(one -> OwnPosition.key(PracticeAccounts.isPractice(account) ? account : null, instrument.id()));
    }

    /** The order window at this security, in a chart with the price under the pointer as its limit. Sends nothing. */
    private static List<MenuItem> ticket(InstrumentActions.Target target, Supplier<FxWorkspace> workspace) {
        // An index cannot be bought, only products on it. The depot has entries of its own, for the pieces held.
        if (target.instrument().isIndex() || target.from() == PanelKind.PORTFOLIO) return List.of();
        BigDecimal price = target.listing() == null || target.price() == null ? null : AlertText.rounded(target.price());
        MenuItem order = new MenuItem("Order" + (price == null ? "" : " zu " + OrderText.price(price)));
        order.setId("order-prepare");
        WorkspaceCommand.PrepareOrder ticket = WorkspaceCommand.PrepareOrder.of(target.instrument(), target.listing());
        order.setOnAction(action -> workspace.get().execute(price == null ? ticket : ticket.with(null, OrderDraft.Type.LIMIT, null, price)));
        return List.of(order);
    }

    /**
     * Open the strategies at this security; the window that is open already takes it over. One that goes along with the
     * others takes them with it, as a click in a list does, so the chart beside it is about the same share.
     */
    public static void checkStrategies(FxWorkspace workspace, Instrument instrument, Listing listing) {
        open(workspace, PanelKind.STRATEGIES, instrument, listing);
    }

    /**
     * Open the evaluation: what a strategy would have brought at this security, and what other rules for selling would
     * have changed.
     *
     * @param request {@code null} for the strategy and the rules looked at last
     */
    public static void tryOut(DesktopContext context, FxWorkspace workspace, Instrument instrument, Listing listing, TradingWorkbench.TryOutRequest request) {
        TradingWorkbench.of(context).tryOutRequestProperty().set(request);
        open(workspace, PanelKind.EVALUATION, instrument, listing);
    }

    /**
     * What a plan is about when it starts in a window that shows a share. A warrant chosen in that window is the one to
     * buy; entry, stop and target are still those of the share.
     *
     * @param chosen what the user has chosen there; may be the share itself or {@code null}
     */
    static TradingWorkbench.PlanRequest about(DesktopContext context, Instrument share, Listing listing, Instrument chosen) {
        TradingWorkbench.PlanRequest about = TradingWorkbench.PlanRequest.about(share, listing);
        if (chosen == null || InstrumentRef.of(chosen).sameInstrument(InstrumentRef.of(share))) return about;
        return about.buying(InstrumentRef.of(chosen), context.research().findOr(ProductLinks.class, ProductLinks.none()).find(chosen).terms().orElse(null));
    }

    private static void open(FxWorkspace workspace, PanelKind kind, Instrument instrument, Listing listing) {
        workspace.execute(WorkspaceCommand.OpenPanel.of(kind)).thenAccept(opened -> {
            if (!opened.ok() || opened.reference() == null) return;
            boolean follows = opened.state().panel(opened.reference()).filter(PanelState::followsFocus).isPresent();
            workspace.execute(follows ? WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing)
                    : WorkspaceCommand.AssignInstrument.of(opened.reference(), instrument, listing));
        });
    }

    /** Open the trade plan; it takes over the instrument in focus or the plan in work. */
    public static void openPlan(FxWorkspace workspace) {
        workspace.execute(new WorkspaceCommand.OpenPanel(PanelKind.TRADE_PLAN, null, null, true));
    }

    /**
     * Plan for a security: the plan that is about it already, otherwise a new one. For a product that is a plan for
     * what moves it, with the product chosen. The report that gave the idea becomes its first sentence.
     */
    public static void planFor(DesktopContext context, FxWorkspace workspace, Instrument instrument,
                               Listing listing, String event, String source, java.time.Instant published) {
        PlanIdea idea = event == null || event.isBlank() ? null : new PlanIdea(PlanIdea.Kind.NEWS, event, source, published, null);
        if (instrument == null) openPlan(workspace);
        else plan(context, workspace, TradingWorkbench.PlanRequest.about(instrument, listing).with(idea));
    }

    /** What opens this plan on the desk in front, e.g. from the notice of its alarm; any thread. */
    public static Runnable opening(DesktopContext context, PlanId plan) {
        return () -> Async.onFx(() -> context.research().find(ActiveDesk.class).map(ActiveDesk::get).ifPresent(workspace -> {
            TradingWorkbench.of(context).activePlanProperty().set(plan);
            openPlan(workspace);
        }));
    }

    /**
     * What brings a position on screen, on the desk in front, e.g. from a notice; any thread.
     *
     * @param key of the position; {@code null} for the list of all
     */
    public static Runnable position(DesktopContext context, String key) {
        return () -> Async.onFx(() -> context.research().find(ActiveDesk.class).map(ActiveDesk::get).ifPresent(workspace -> {
            TradingWorkbench.of(context).positionRequestProperty().set(key);
            workspace.execute(new WorkspaceCommand.OpenPanel(PanelKind.POSITIONS, null, null, true));
        }));
    }

    /** Open the trade plan with everything another window has to give it. */
    public static void plan(DesktopContext context, FxWorkspace workspace, TradingWorkbench.PlanRequest request) {
        TradingWorkbench.of(context).planRequestProperty().set(request);
        openPlan(workspace);
    }

    /**
     * Take a finder row as the product of the plan. Its terms are read on the worker; {@code status} receives the
     * outcome on the FX thread.
     */
    public static void takeProduct(DesktopContext context, FxWorkspace workspace, FinderKind kind, DerivativeHit hit,
                                   Consumer<String> status) {
        takeProduct(context, workspace, kind, hit, null, status);
    }

    /**
     * @param underlying the underlying of the search the row came from; {@code null} when it is not known for
     *                   certain. A finder row does not name it, and the valuation needs it for dividends.
     */
    public static void takeProduct(DesktopContext context, FxWorkspace workspace, FinderKind kind, DerivativeHit hit,
                                   Instrument underlying, Consumer<String> status) {
        TradingDesk desk = context.trading();
        InstrumentRef product = InstrumentRef.ofWkn(hit.identifier(), hit.name());
        desk.environment().worker().execute(() -> {
            Optional<DerivativeTerms> terms;
            try {
                terms = desk.derivatives().terms(kind, hit).map(read -> UnderlyingLink.attach(read, underlying));
            } catch (RuntimeException unreadable) {
                // The plan looks the product up by itself.
                terms = Optional.empty();
            }
            DerivativeTerms known = terms.orElse(null);
            Async.onFx(() -> {
                status.accept(product.label() + " steht jetzt im Handelsplan.");
                plan(context, workspace, TradingWorkbench.PlanRequest.about(underlying == null ? ProductLinks.instrument(product) : underlying, null).buying(product, known));
            });
        });
    }
}
