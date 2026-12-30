package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.informer.IndexBrowserView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableMap;
import javafx.scene.Node;

/** Market overview (indexes, sectors, regions, companies) from the Informer data; no instrument changes it. */
final class IndexBrowserPanel implements WorkspacePanel {
    private final IndexBrowserView view;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Marktübersicht");

    IndexBrowserPanel(DesktopContext context, FxWorkspace workspace) {
        view = new IndexBrowserView(context, workspace);
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void scopeChanged(MarketScope scope) {
        view.show(scope);
    }

    @Override public ObservableMap<MarketScope.Part, String> outOfScope() {
        return view.gaps();
    }

    @Override public void close() {
        view.close();
    }
}
