package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/** The window "Trefferquoten" as a part of the workspace. It has something to show without a chosen share. */
final class HitRatePanel implements WorkspacePanel {
    private final HitRateView view;

    HitRatePanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        view = new HitRateView(context.research(), context.worker(), workspace, state.panelId());
        view.login(context.connection());
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return new ReadOnlyStringWrapper(PanelKind.HIT_RATES.label()).getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return view.options();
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
