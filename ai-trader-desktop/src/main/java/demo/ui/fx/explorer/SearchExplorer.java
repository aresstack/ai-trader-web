package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.InstrumentSearchView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;

/** Instrument search whose hits drive the workspace selection, the order ticket and watchlists. */
public final class SearchExplorer implements ExplorerView {
    private final InstrumentSearchView view;
    private final BorderPane root = new BorderPane();

    private final FxWorkspace workspace;

    public SearchExplorer(DesktopContext context, FxWorkspace workspace) {
        this.workspace = workspace;
        view = new InstrumentSearchView(context.overview(), "", new InstrumentSearchView.Actions(this::select, this::order));
        view.attachActions(context.research());
        view.showStars(context, workspace);
        HBox top = new HBox(view.toolbarActions().toArray(new Node[0]));
        top.setPadding(new Insets(6));
        top.getStyleClass().add("panel-toolbar");
        root.setTop(top);
        root.setCenter(view);
    }

    @Override public Node node() {
        return root;
    }

    void search(String query) {
        view.search(query);
    }

    /** Double-click, Enter or "Chart öffnen": a new, independent chart window; no other window changes. */
    private void select(Instrument instrument) {
        workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, null));
    }

    private void order(Instrument instrument) {
        workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument));
        workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
    }

    @Override public void close() {
        view.close();
    }
}
