package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.PlanId;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the other windows (finder, depot, chart, news) hand over to the trading system. Nothing
 * here sends an order; a product only becomes a new version of the plan.
 */
public final class TradingActions {
    /** Place of the trading windows in the common menu, among the entries that open windows. */
    private static final int ORDER = 300;

    private TradingActions() {
    }

    /**
     * "Handelsplan" and "Strategien prüfen" in the right-click menu of every security.
     *
     * @param workspace the desk in front at the moment of the click
     */
    public static void install(DesktopContext context, Supplier<FxWorkspace> workspace) {
        context.research().find(InstrumentActions.class).ifPresent(actions -> actions.register("trading", ORDER, target -> {
            MenuItem plan = new MenuItem("Handelsplan");
            plan.setOnAction(action -> planFor(context, workspace.get(), target.instrument(), target.listing(), "", "", null));
            MenuItem strategies = new MenuItem("Strategien prüfen");
            strategies.setOnAction(action -> checkStrategies(workspace.get(), target.instrument(), target.listing()));
            return List.of(plan, strategies);
        }));
    }

    /** Open the strategies at this security; the window that is open already takes it over. */
    public static void checkStrategies(FxWorkspace workspace, Instrument instrument, com.aresstack.aitrader.domain.Listing listing) {
        workspace.execute(new WorkspaceCommand.OpenPanel(PanelKind.STRATEGIES, null, null, true)).thenAccept(opened -> {
            if (opened.ok() && opened.reference() != null) {
                workspace.execute(WorkspaceCommand.AssignInstrument.of(opened.reference(), instrument, listing));
            }
        });
    }

    /** Freeze the finder rows as shown and open the product comparison with them. */
    public static void compare(DesktopContext context, FxWorkspace workspace, FinderKind kind, Instrument underlying,
                               List<DerivativeHit> hits) {
        TradingDesk desk = context.trading();
        TradingWorkbench.of(context).offerProperty()
                .set(new TradingWorkbench.Offer(kind, underlying, hits, desk.environment().clock().instant()));
        workspace.execute(new WorkspaceCommand.OpenPanel(PanelKind.PRODUCT_COMPARISON, null, null, true));
    }

    /** Open the trade plan; it takes over the instrument in focus or the plan in work. */
    public static void openPlan(FxWorkspace workspace) {
        workspace.execute(new WorkspaceCommand.OpenPanel(PanelKind.TRADE_PLAN, null, null, true));
    }

    /**
     * Work on the thesis for an instrument: the plan that already trades it as product or
     * underlying, otherwise a new draft. A message that triggered the idea prefills the draft.
     */
    public static void planFor(DesktopContext context, FxWorkspace workspace, Instrument instrument,
                               com.aresstack.aitrader.domain.Listing listing, String event, String source, java.time.Instant published) {
        TradingWorkbench workbench = TradingWorkbench.of(context);
        if (instrument != null) {
            InstrumentRef reference = InstrumentRef.of(instrument);
            Optional<PlanId> asProduct = Optional.empty();
            try {
                asProduct = context.trading().plans().plans().stream()
                        .filter(plan -> plan.current().product().map(reference::sameInstrument).orElse(false))
                        .map(plan -> plan.id()).findFirst();
            } catch (RuntimeException unavailable) {
                // Without the plan service the window explains itself.
            }
            if (asProduct.isPresent()) workbench.activePlanProperty().set(asProduct.get());
            else workbench.planRequestProperty().set(new TradingWorkbench.PlanRequest(instrument, listing,
                    event == null ? "" : event, source == null ? "" : source, published));
        }
        openPlan(workspace);
    }

    /**
     * Take a finder row as the product of the plan in work. Runs on the worker; {@code status}
     * receives the outcome on the FX thread.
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
                                   com.aresstack.aitrader.domain.Instrument underlying, Consumer<String> status) {
        TradingDesk desk = context.trading();
        PlanId active = TradingWorkbench.of(context).activePlanProperty().get();
        if (active == null) {
            openPlan(workspace);
            status.accept("Noch kein Handelsplan in Arbeit. Erst die These festhalten, dann das Produkt übernehmen.");
            return;
        }
        InstrumentRef product = InstrumentRef.ofWkn(hit.identifier(), hit.name());
        desk.environment().worker().execute(() -> {
            String outcome;
            try {
                Optional<DerivativeTerms> terms;
                try {
                    terms = desk.derivatives().terms(kind, hit)
                            .map(read -> com.aresstack.aitrader.application.trading.derivative.UnderlyingLink.attach(read, underlying));
                } catch (RuntimeException unreadable) {
                    terms = Optional.empty();
                }
                desk.plans().revise(active, PlanChange.product(product, terms.orElse(null), null),
                        "Produkt gewählt: " + product.label());
                outcome = product.label() + " steht jetzt als Produkt im Handelsplan"
                        + (terms.isEmpty() ? " (Produktdaten noch nicht gelesen)." : ".");
            } catch (RuntimeException failure) {
                outcome = failure.getMessage() == null ? "Das Produkt konnte nicht übernommen werden." : failure.getMessage();
            }
            String message = outcome;
            Async.onFx(() -> {
                status.accept(message);
                openPlan(workspace);
            });
        });
    }
}
