package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.InstrumentSearchView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;

import java.util.List;
import java.util.Optional;

/** Instrument search whose hits drive the workspace selection, the order ticket and watchlists. */
public final class SearchExplorer implements ExplorerView {
    private final DesktopContext context;
    private final InstrumentSearchView view;
    private final BorderPane root = new BorderPane();

    private final FxWorkspace workspace;

    public SearchExplorer(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        view = new InstrumentSearchView(context.overview(), "", new InstrumentSearchView.Actions(
                this::select, this::order, this::addToWatchlist));
        view.attachActions(context.research());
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

    /** Resolve the preferred listing off the FX thread, then add it to the first watchlist. */
    private void addToWatchlist(Instrument instrument) {
        context.worker().execute(() -> {
            try {
                List<Listing> listings = context.overview().listings(instrument);
                Optional<Listing> chosen = context.listingPreference().choose(instrument, listings);
                if (chosen.isEmpty()) {
                    workspace.reportFailure("Kein Handelsplatz für " + instrument.name() + ".");
                    return;
                }
                workspace.execute(new WorkspaceCommand.AddToWatchlist(null, instrument.name(), chosen.get(),
                        instrument.isin(), instrument.wkn()));
            } catch (RuntimeException failure) {
                workspace.reportFailure(
                        failure.getMessage() == null ? "Handelsplätze nicht verfügbar." : failure.getMessage());
            }
        });
    }

    @Override public void close() {
        view.close();
    }
}
