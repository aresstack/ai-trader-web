package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.OwnOrdersView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** Own orders; picking one shows its instrument in the windows linked with this one. */
final class OrdersPanel implements WorkspacePanel {
    private final OwnOrdersView view;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Orders");

    OrdersPanel(DesktopContext context, FxWorkspace workspace) {
        view = new OwnOrdersView(context.orders(), new demo.ui.fx.account.InstrumentNames(context.accountOverview(), context.overview(), context.worker()),
                context.research());
        view.attachAccounts(context.accountOverview());
        if (context.research() != null) context.research().find(demo.ui.fx.OrderDesk.class).ifPresent(view::attachOrderDesk);
        view.setOnInstrument(workspace::pick);
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        view.setSelectedInstrument(selection == null ? null : selection.instrument().id());
    }

    @Override public void close() {
        view.close();
    }
}
