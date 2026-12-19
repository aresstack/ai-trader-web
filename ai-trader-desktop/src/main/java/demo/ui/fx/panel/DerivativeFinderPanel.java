package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.informer.DerivativeFinderView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

/** A derivative finder; while linked to a group, the group's selection is offered as the underlying. */
final class DerivativeFinderPanel implements WorkspacePanel {
    private final DerivativeFinderView view;
    private PanelState state;

    DerivativeFinderPanel(PanelState state, FinderKind kind, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        view = new DerivativeFinderView(kind, context, workspace);
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return view.titleProperty();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    @Override public void selectionChanged(Selection selection) {
        if (selection != null && state.linked()) view.followSelection(selection.instrument());
    }

    @Override public void close() {
        view.close();
    }
}
