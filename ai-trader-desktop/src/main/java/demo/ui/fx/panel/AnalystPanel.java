package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.informer.AnalystView;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** Analyst ratings of the group's selection. */
final class AnalystPanel implements WorkspacePanel {
    private final AnalystView view;

    AnalystPanel(DesktopContext context) {
        view = new AnalystView(context);
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return view.titleProperty();
    }

    @Override public void refresh() {
        view.refresh();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        view.show(selection == null ? null : selection.instrument());
    }

    @Override public void close() {
        view.close();
    }
}
