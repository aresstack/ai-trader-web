package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.finder.ComparisonView;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/** The window with several products on the share of the window beside each other. */
final class ProductComparisonPanel implements WorkspacePanel {
    private final ComparisonView view;
    private CompactInstrumentSearch search;

    ProductComparisonPanel(PanelState state, FinderDesk desk, DesktopContext context, FxWorkspace workspace) {
        view = new ComparisonView(desk, workspace, state.panelId());
        if (context.overview() == null) return;
        search = new CompactInstrumentSearch(context.overview(), context.worker(), "comparison-share-" + state.panelId());
        search.setMaxWidth(360);
        search.setOnChosen(instrument -> workspace.execute(WorkspaceCommand.AssignInstrument.of(state.panelId(), instrument, null)));
        view.offerSearch(search);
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

    /** The window asks for a share itself. */
    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public boolean asksForInstrument() {
        return true;
    }

    @Override public void refresh() {
        view.refresh();
    }

    @Override public void apply(PanelState updated) {
    }

    @Override public void selectionChanged(Selection next) {
        view.follow(next == null ? null : next.instrument());
    }

    @Override public void close() {
        if (search != null) search.hide();
        view.close();
    }
}
