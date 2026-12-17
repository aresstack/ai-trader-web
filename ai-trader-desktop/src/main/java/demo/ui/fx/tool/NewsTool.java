package demo.ui.fx.tool;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.LiveNewsView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;

/** Headlines following group A; the instrument filter is on by default and toggled in the view. */
public final class NewsTool implements AutoCloseable {
    private final LiveNewsView view;
    private final Subscription events;

    public NewsTool(DesktopContext context, FxWorkspace workspace) {
        view = new LiveNewsView(context.news(), context.articles(), context.connection());
        view.setOnlySelectedInstrument(true);
        view.showFilterToggle(true);
        events = workspace.onEvent(this::onEvent);
        workspace.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(selection -> view.setInstrumentFilter(selection.instrument()));
    }

    public Node node() {
        return view;
    }

    private void onEvent(WorkspaceEvent event) {
        if (event instanceof WorkspaceEvent.InstrumentSelected selected && WorkspaceState.DEFAULT_GROUP.equals(selected.group())) {
            view.setInstrumentFilter(selected.selection().instrument());
        }
        if (event instanceof WorkspaceEvent.NewsArticleOpened opened) view.openArticle(opened.articleId());
    }

    @Override public void close() {
        events.close();
        view.close();
    }
}
