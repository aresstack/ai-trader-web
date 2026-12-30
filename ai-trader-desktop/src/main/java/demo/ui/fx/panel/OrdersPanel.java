package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.OwnOrdersView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** Read-only own orders; picking an order selects its instrument in the panel's group. */
final class OrdersPanel implements WorkspacePanel {
    private final OwnOrdersView view;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Orders");
    private PanelState state;

    OrdersPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        view = new OwnOrdersView(context.orders(), new demo.ui.fx.account.InstrumentNames(context.accountOverview(), context.overview(), context.worker()),
                context.research());
        view.attachAccounts(context.accountOverview());
        if (context.research() != null) context.research().find(demo.ui.fx.OrderDesk.class).ifPresent(view::attachOrderDesk);
        view.setOnInstrument(instrumentId -> workspace.execute(
                WorkspaceCommand.SelectInstrument.byId(this.state.group(), instrumentId).from(this.state.panelId())));
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    @Override public void selectionChanged(Selection selection) {
        view.setSelectedInstrument(selection == null ? null : selection.instrument().id());
    }

    @Override public void close() {
        view.close();
    }
}
