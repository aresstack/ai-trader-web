package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** The screener as a window of its own and as a tab of the market overview; independent of the selection. */
final class ScreenerPanel implements WorkspacePanel {
    private final ScreenerView view;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Screener");

    ScreenerPanel(ScreenerView view) {
        this.view = view;
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        view.close();
    }
}
