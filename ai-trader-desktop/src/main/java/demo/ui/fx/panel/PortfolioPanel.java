package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.PortfolioView;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** Read-only account positions and cash; independent of the selection. */
final class PortfolioPanel implements WorkspacePanel {
    private final PortfolioView view;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Depot");

    PortfolioPanel(DesktopContext context) {
        view = new PortfolioView(context.accountOverview());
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
    }
}
