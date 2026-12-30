package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/** The window "Rücksetzer" as a part of the workspace. It finds its stocks by itself and needs none to be chosen. */
final class PullbackPanel implements WorkspacePanel {
    private final PullbackView view;

    PullbackPanel(PullbackDesk desk, PanelState state, DesktopContext context, FxWorkspace workspace) {
        view = new PullbackView(desk, context, workspace, state.panelId());
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return view.titleProperty();
    }

    @Override public List<MenuItem> options() {
        return view.options();
    }

    @Override public Presentable presentable() {
        return view.presentable();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        view.selected(selection == null ? null : selection.instrument());
    }

    @Override public void close() {
        view.close();
    }
}
