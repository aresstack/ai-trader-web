package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import demo.ui.fx.watchlist.WatchWindow;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.function.Consumer;

/** The watchlist as one of the explorers; everything it shows and does lives in {@link WatchWindow}. */
public final class WatchlistExplorer implements ExplorerView {
    private final WatchWindow window;

    public WatchlistExplorer(DesktopContext context, FxWorkspace workspace) {
        this(context, workspace, WatchlistSettings.defaults(), settings -> { });
    }

    public WatchlistExplorer(DesktopContext context, FxWorkspace workspace, WatchlistSettings initial,
                             Consumer<WatchlistSettings> onSettingsChanged) {
        window = new WatchWindow(context, workspace, initial, onSettingsChanged);
    }

    @Override public Node node() {
        return window.node();
    }

    /** Current layout of this view. */
    public WatchlistSettings settings() {
        return window.settings();
    }

    /** Apply a layout from the workspace; echoes of this view's own changes are ignored. */
    public void applySettings(WatchlistSettings updated) {
        window.applySettings(updated);
    }

    /** Menu entries for the panel frame: column choice and export. */
    public List<MenuItem> options() {
        return window.options();
    }

    /** CSV export and print of the shown watchlist as displayed. */
    public List<MenuItem> exportOptions() {
        return window.exportOptions();
    }

    CsvTable exportTable(boolean selectionOnly) {
        return window.exportTable(selectionOnly);
    }

    @Override public void close() {
        window.close();
    }
}
