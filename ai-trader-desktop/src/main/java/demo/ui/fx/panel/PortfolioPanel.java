package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.DepotCurrency;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.PositionValuation;
import demo.ui.fx.PortfolioView;
import demo.ui.fx.account.PositionValuationModel;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

import com.aresstack.aitrader.application.workspace.CommandResult;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Account positions, valuation and cash; independent of the selection. A double click hands the position's
 * instrument to the linked windows, like one in the watchlist; its context actions open a chart of its own, news
 * or the order tool for it.
 * Orders are only prepared, never transmitted from here.
 */
final class PortfolioPanel implements WorkspacePanel {
    private final PositionValuationModel valuation;
    private final PortfolioView view;
    private final FxWorkspace workspace;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Depot");

    PortfolioPanel(DesktopContext context, FxWorkspace workspace) {
        this.workspace = workspace;
        valuation = new PositionValuationModel(context.accountOverview(), context.overview(),
                context.listingPreference(), context.worker(), demo.ui.fx.DemoMode.active() ? demo.ui.fx.DemoMode.clock() : Clock.systemUTC(),
                context.research() == null ? CurrencyRates.none() : context.research().findOr(CurrencyRates.class, CurrencyRates.none()));
        view = new PortfolioView(context.accountOverview(), valuation, new PortfolioView.Actions(
                this::openChart, this::openNews, this::prepareOrder, this::prepareSale));
        if (context.research() != null) {
            view.attachActions(context.research());
            view.attachLinks(context.research().findOr(ProductLinks.class, ProductLinks.none()));
            context.research().find(demo.ui.fx.practice.PracticeDesk.class).ifPresent(view::attachPractice);
            context.research().find(DepotCurrency.class).ifPresent(view::attachCurrency);
            context.research().find(demo.ui.fx.account.DepotDesk.class).ifPresent(desk -> view.attachDesk(desk, context.worker(),
                    () -> context.orders() == null ? List.of() : List.copyOf(context.orders().orders())));
            view.attachProduct(demo.ui.fx.research.product.ProductView.of(context.research(), demo.ui.fx.research.product.ProductView.Size.SMALL));
        }
        view.attachPicks(workspace);
    }

    /** For the order window, whatever chain this one has. Commands run independently; anything depending on the selection must wait for this result. */
    private CompletableFuture<CommandResult> select(PositionValuation position) {
        String group = WorkspaceState.DEFAULT_GROUP;
        if (position.instrument() != null) {
            return workspace.execute(WorkspaceCommand.SelectInstrument.of(group, position.instrument(), position.listing()));
        }
        return workspace.execute(WorkspaceCommand.SelectInstrument.byId(group, position.position().instrumentId()));
    }

    /** A new, independent chart window of the position; no other window changes. */
    private void openChart(PositionValuation position) {
        workspace.execute(position.instrument() != null
                ? WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, position.instrument(), position.listing())
                : new WorkspaceCommand.OpenInstrumentPanel(PanelKind.CHART, null, null, position.position().instrumentId()));
    }

    private void openNews(PositionValuation position) {
        select(position);
        workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.NEWS, true));
    }

    private void prepareOrder(PositionValuation position) {
        select(position);
        workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
    }

    /** Pre-fill a sale of the held quantity; the order type and limit stay with the user. */
    private void prepareSale(PositionValuation position) {
        // Only after this position's instrument is selected, so the quantity never lands on another one.
        select(position).thenAccept(selected -> {
            if (!selected.ok()) return; // execute() already reported the failure.
            workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            workspace.execute(new WorkspaceCommand.PrepareOrder(WorkspaceState.DEFAULT_GROUP, OrderDraft.Side.SELL,
                    null, position.position().quantity(), null, null, null));
        });
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public java.util.List<javafx.scene.control.MenuItem> options() {
        return view.exportOptions();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        view.close();
        valuation.close();
    }
}
