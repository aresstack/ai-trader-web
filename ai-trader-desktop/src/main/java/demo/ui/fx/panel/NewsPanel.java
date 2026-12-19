package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.LiveNewsView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;

import java.util.ArrayList;
import java.util.List;

/** Headlines, optionally restricted to the group's instrument when the provider tags them. */
final class NewsPanel implements WorkspacePanel {
    private final LiveNewsView view;
    private final DesktopContext context;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Nachrichten");
    private final CheckMenuItem onlySelected = new CheckMenuItem("Nur ausgewähltes Instrument");
    private final com.aresstack.aitrader.application.port.Subscription events;
    private PanelState state;

    NewsPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        view = new LiveNewsView(context.news(), context.articles(), context.connection());
        onlySelected.setOnAction(event -> workspace.execute(
                new WorkspaceCommand.ConfigureNews(this.state.panelId(), onlySelected.isSelected())));
        view.showFilterToggle(true);
        view.setOnOnlySelectedChanged(value -> workspace.execute(
                new WorkspaceCommand.ConfigureNews(this.state.panelId(), value)));
        events = workspace.onEvent(event -> {
            if (event instanceof com.aresstack.aitrader.application.workspace.WorkspaceEvent.NewsArticleOpened opened) {
                view.openArticle(opened.articleId());
            }
        });
        apply(state);
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        items.add(onlySelected);
        items.add(new SeparatorMenuItem());
        items.addAll(view.layoutOptions());
        items.add(new SeparatorMenuItem());
        items.addAll(view.exportOptions());
        return items;
    }

    @Override public void refresh() {
        view.refresh();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        boolean restrict = updated.settings() instanceof PanelSettings.NewsSettings settings
                && settings.onlySelectedInstrument();
        onlySelected.setSelected(restrict);
        view.setOnlySelectedInstrument(restrict);
    }

    @Override public void selectionChanged(Selection selection) {
        view.setInstrumentFilter(selection == null ? null : selection.instrument());
        title.set(selection == null ? "Nachrichten" : "Nachrichten – " + selection.instrument().name());
    }

    @Override public void close() {
        events.close();
        view.close();
    }
}
