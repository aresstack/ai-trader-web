package demo.ui.fx.explorer;

import demo.ui.fx.PortfolioView;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.Node;

/** Account positions in the sidebar; selection follows once non-empty positions are confirmed. */
public final class PortfolioExplorer implements ExplorerView {
    private final PortfolioView view;

    public PortfolioExplorer(DesktopContext context) {
        view = new PortfolioView(context.accountOverview());
    }

    @Override public Node node() {
        return view;
    }

    @Override public void close() {
        view.close();
    }
}
