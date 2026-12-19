package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.explorer.WatchlistExplorer;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/** Watchlist quote table whose column layout, sorting and folded groups are stored per panel. */
final class WatchlistPanel implements WorkspacePanel {
    private final WatchlistExplorer explorer;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Watchlist");
    private PanelState state;

    WatchlistPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        explorer = new WatchlistExplorer(context, workspace, settingsOf(state),
                settings -> workspace.execute(new WorkspaceCommand.ConfigureWatchlist(this.state.panelId(), settings)));
    }

    private static WatchlistSettings settingsOf(PanelState state) {
        return state.settings() instanceof WatchlistSettings settings ? settings : WatchlistSettings.defaults();
    }

    @Override public Node node() {
        return explorer.node();
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return explorer.options();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        explorer.applySettings(settingsOf(updated));
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        explorer.close();
    }
}
