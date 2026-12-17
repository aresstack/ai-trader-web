package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.explorer.WatchlistExplorer;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Label;

/** Create panel content for a panel state; unknown kinds get an honest placeholder. */
public final class PanelFactory {
    private final DesktopContext context;

    public PanelFactory(DesktopContext context) {
        this.context = context;
    }

    public WorkspacePanel create(PanelState state, FxWorkspace workspace) {
        return switch (state.kind()) {
            case CHART -> new ChartPanel(state, context, workspace);
            case NEWS -> new NewsPanel(state, context, workspace);
            case QUOTE -> new QuotePanel(context);
            case PORTFOLIO -> new PortfolioPanel(context);
            case WATCHLIST -> wrap(new WatchlistExplorer(context, workspace), "Watchlist");
            case ORDERS -> placeholder("Orders", "Eigene Orders: Der lesende Datenvertrag ist noch nicht bestätigt.");
            case PERFORMANCE -> placeholder("Entwicklung", "Multi-Timeframe-Übersicht folgt mit dem Analysemodul.");
        };
    }

    private static WorkspacePanel wrap(WatchlistExplorer explorer, String name) {
        ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(name);
        return new WorkspacePanel() {
            @Override public Node node() { return explorer.node(); }
            @Override public ObservableValue<String> title() { return title.getReadOnlyProperty(); }
            @Override public void apply(PanelState state) { }
            @Override public void selectionChanged(Selection selection) { }
            @Override public void close() { explorer.close(); }
        };
    }

    private static WorkspacePanel placeholder(String name, String message) {
        ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(name);
        Label label = new Label(message);
        label.getStyleClass().add("placeholder");
        label.setWrapText(true);
        label.setPadding(new javafx.geometry.Insets(12));
        return new WorkspacePanel() {
            @Override public Node node() { return label; }
            @Override public ObservableValue<String> title() { return title.getReadOnlyProperty(); }
            @Override public void apply(PanelState state) { }
            @Override public void selectionChanged(Selection selection) { }
            @Override public void close() { }
        };
    }
}
