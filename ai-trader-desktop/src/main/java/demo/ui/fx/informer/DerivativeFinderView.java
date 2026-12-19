package demo.ui.fx.informer;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;

import java.util.ArrayList;
import java.util.List;

/**
 * A derivative finder with several searches side by side: one tab per search, a "+" tab that
 * opens another, each tab its own criteria, result and paging. The panel title names the
 * active tab's underlying; the group's selection reaches the active tab when it follows.
 */
public final class DerivativeFinderView extends BorderPane implements AutoCloseable {
    private final FinderKind kind;
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final ReadOnlyStringWrapper title;
    private final TabPane tabs = new TabPane();
    private final Tab plus = new Tab();
    private final List<DerivativeSearchView> searches = new ArrayList<>();
    private int counter;
    private boolean adding;

    public DerivativeFinderView(FinderKind kind, DesktopContext context, FxWorkspace workspace) {
        this.kind = kind;
        this.context = context;
        this.workspace = workspace;
        title = new ReadOnlyStringWrapper(kind.label());
        tabs.setId("finder-tabs");
        tabs.getStyleClass().add("finder-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.SELECTED_TAB);
        tabs.setTabMinWidth(40);
        plus.setGraphic(Icons.of(Icons.PLUS, 12));
        plus.setClosable(false);
        plus.setTooltip(new Tooltip("Weitere Suche"));
        tabs.getTabs().add(plus);
        tabs.getSelectionModel().selectedItemProperty().addListener((observable, oldTab, tab) -> {
            if (tab == plus && !adding) addSearch();
            else retitle();
        });
        addSearch();
        setCenter(tabs);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** Open another search tab in front of the "+" and make it the active one. */
    public DerivativeSearchView addSearch() {
        adding = true;
        try {
            DerivativeSearchView search = new DerivativeSearchView(kind, context, workspace, searches.isEmpty());
            Tab tab = new Tab();
            tab.setContent(search);
            tab.textProperty().bind(search.tabTitleProperty());
            tab.setOnClosed(event -> {
                searches.remove(search);
                search.close();
                if (tabs.getTabs().size() == 1) addSearch();
                retitle();
            });
            counter++;
            searches.add(search);
            tabs.getTabs().add(tabs.getTabs().size() - 1, tab);
            tabs.getSelectionModel().select(tab);
            search.tabTitleProperty().addListener((observable, oldValue, value) -> retitle());
            retitle();
            return search;
        } finally {
            adding = false;
        }
    }

    public DerivativeSearchView activeSearch() {
        Tab tab = tabs.getSelectionModel().getSelectedItem();
        return tab == null || tab == plus || !(tab.getContent() instanceof DerivativeSearchView view) ? null : view;
    }

    public int searchCount() {
        return searches.size();
    }

    private void retitle() {
        DerivativeSearchView active = activeSearch();
        String underlying = active == null ? "" : active.tabTitleProperty().getValue();
        title.set(underlying.isEmpty() || underlying.equals("Neue Suche") ? kind.label() : kind.label() + " · " + underlying);
    }

    /** The selection becomes the underlying of the active search while that one follows. */
    public void followSelection(Instrument instrument) {
        DerivativeSearchView active = activeSearch();
        if (active != null && active.follows()) active.followSelection(instrument);
    }

    @Override public void close() {
        for (DerivativeSearchView search : searches) search.close();
        searches.clear();
    }
}
