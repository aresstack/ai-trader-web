package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import demo.ui.fx.explorer.PortfolioExplorer;
import demo.ui.fx.explorer.SearchExplorer;
import demo.ui.fx.explorer.WatchlistExplorer;
import demo.ui.fx.panel.OrderPanel;
import demo.ui.fx.tool.AssistantTool;
import demo.ui.fx.tool.NewsTool;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.toolwindow.ToolPlacement;
import demo.ui.fx.toolwindow.ToolWindow;
import demo.ui.fx.toolwindow.ToolWindowModel;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;

import java.util.ArrayList;
import java.util.List;

/**
 * The tool windows one perspective offers, bound to that perspective's workspace. Only tools
 * with a real data source are registered; placeholders would be functionless icons.
 */
final class ToolCatalog {
    private final List<AutoCloseable> created = new ArrayList<>();

    void register(ToolWindowModel model, DesktopContext context, FxWorkspace workspace) {
        model.register(new ToolWindow(PerspectiveTemplates.WATCHLIST, "Watchlist", Icons.STAR, ToolPlacement.LEFT_TOP,
                () -> keep(new WatchlistExplorer(context, workspace)).node()));
        model.register(new ToolWindow(PerspectiveTemplates.SEARCH, "Suche", Icons.SEARCH, ToolPlacement.LEFT_TOP,
                () -> keep(new SearchExplorer(context, workspace)).node()));
        model.register(new ToolWindow(PerspectiveTemplates.PORTFOLIO, "Depot", Icons.BRIEFCASE, ToolPlacement.LEFT_BOTTOM,
                () -> keep(new PortfolioExplorer(context)).node()));
        model.register(new ToolWindow(PerspectiveTemplates.ASSISTANT, "KI-Assistent", Icons.CHAT, ToolPlacement.RIGHT_TOP,
                () -> keep(new AssistantTool(workspace)).node()));
        model.register(new ToolWindow(PerspectiveTemplates.ORDER, "Order", Icons.TICKET, ToolPlacement.RIGHT_TOP,
                () -> keep(new OrderPanel(context, workspace)).node()));
        model.register(new ToolWindow(PerspectiveTemplates.NEWS, "Nachrichten", Icons.NEWS, ToolPlacement.RIGHT_BOTTOM,
                () -> keep(new NewsTool(context, workspace)).node()));
    }

    private <T extends AutoCloseable> T keep(T tool) {
        created.add(tool);
        return tool;
    }

    void close() {
        for (AutoCloseable tool : created) {
            try {
                tool.close();
            } catch (Exception ignored) {
                // Closing is best effort during shutdown.
            }
        }
        created.clear();
    }
}
