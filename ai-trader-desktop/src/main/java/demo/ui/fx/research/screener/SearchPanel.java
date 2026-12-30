package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The searches as a window of their own and as a tab of the market overview. The lists somebody brings from Finviz by hand
 * are kept in the menu of the window.
 */
final class SearchPanel implements WorkspacePanel {
    private final StackPane root = new StackPane();
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Screener");
    private final SearchView view;
    private final Supplier<ScreenerView> imported;
    private final DetailPresentation presentation;
    private ScreenerView lists;

    /** @param imported builds the view of the lists from Finviz when it is asked for */
    SearchPanel(SearchView view, Supplier<ScreenerView> imported) {
        this.view = view;
        this.imported = imported;
        this.presentation = new DetailPresentation(view.detail(), "Chart des ausgewählten Treffers", view::loading);
        root.getChildren().add(view);
        root.setMinSize(0, 0);
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        boolean other = lists != null && lists.isVisible();
        if (!other) {
            items.addAll(view.options());
            items.add(new SeparatorMenuItem());
        }
        MenuItem swap = new MenuItem(other ? "Zurück zu den Suchen" : "Listen aus Finviz");
        swap.setOnAction(event -> swap(!other));
        items.add(swap);
        return items;
    }

    private void swap(boolean toLists) {
        if (toLists && lists == null) {
            lists = imported.get();
            root.getChildren().add(lists);
        }
        if (lists != null) lists.setVisible(toLists);
        view.setVisible(!toLists);
        title.set(toLists ? "Listen aus Finviz" : "Screener");
    }

    @Override public Presentable presentable() {
        return lists != null && lists.isVisible() ? null : presentation;
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        view.close();
        if (lists != null) lists.close();
    }
}
