package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.finder.CriteriaView;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.research.finder.ProductFinderView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.PanelHeader;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The window for warrants or for certificates: the search by what the user expects of a share, and behind "Alle
 * Kriterien" every field of the provider's own finder. Each tab is a search of its own, about its own security; for a
 * warrant that is the share behind it. The tab in front is the window.
 */
final class DerivativeFinderPanel implements WorkspacePanel {
    private static final String EVERYTHING = "Alle Kriterien";

    /** What one tab has for itself. */
    private static final class Tab {
        private boolean everything;
        /** Made once somebody wants to see it: the form is read from the provider only then. */
        private CriteriaView criteria;
        /** How the search stood when another tab came to the front; null while there is nothing to go back to. */
        private ProductFinderView.Stand stand;

        Tab(boolean everything) {
            this.everything = everything;
        }

        void close() {
            if (criteria != null) criteria.close();
            criteria = null;
        }
    }

    private final FinderKind kind;
    private final FxWorkspace workspace;
    private final FinderDesk desk;
    private final WindowTabs row;
    private final Subscription opened;
    private final StackPane content = new StackPane();
    private final BorderPane root = new BorderPane(content);
    private final ToggleIconButton all = PanelHeader.alsoInMenu(new ToggleIconButton(Icons.FILTER, EVERYTHING));
    private final ProductFinderView finder;
    /** By their id. One that was closed stays known: it may come back with "Rückgängig". */
    private final Map<String, Tab> tabs = new HashMap<>();
    private String front;
    /** A tab has come to the front, the first one of a new window too; what it is about is told next. */
    private boolean turned = true;
    private CompactInstrumentSearch search;
    /** The criteria that were seen last; those of a further tab begin where these stand. */
    private CriteriaView seen;

    DerivativeFinderPanel(PanelState state, FinderKind kind, FinderDesk desk, DesktopContext context, FxWorkspace workspace) {
        this.kind = kind;
        this.desk = desk;
        this.workspace = workspace;
        front = state.tab();
        finder = new ProductFinderView(kind, desk, workspace, state.panelId());
        row = new WindowTabs(state.panelId(), workspace, context);
        row.row().setId("finder-tabs-" + state.panelId());
        root.setTop(row.row());
        root.setMinSize(0, 0);
        content.setMinSize(0, 0);
        if (context.overview() != null) {
            search = new CompactInstrumentSearch(context.overview(), context.worker(), "finder-share-" + state.panelId());
            search.setMaxWidth(360);
            search.setOnChosen(instrument -> workspace.execute(WorkspaceCommand.AssignInstrument.of(state.panelId(), instrument, null)));
        }
        finder.setOnShare(this::show);
        all.setId("finder-all-criteria");
        AdvisorMay.press(all);
        all.setOnAction(event -> choose(all.isSelected()));
        opened = desk.window(state.panelId(), () -> turn(finder.share()));
        show();
    }

    // ── Tabs ────────────────────────────────────────────────────

    /** The one in front; a new one begins with the view the user saw last. */
    private Tab tab() {
        return tabs.computeIfAbsent(front, id -> new Tab(desk.criteria(kind)));
    }

    @Override public void apply(PanelState updated) {
        if (!updated.tab().equals(front)) {
            tab().stand = finder.stand();
            front = updated.tab();
            turned = true;
        }
        tabs.forEach((id, tab) -> {
            if (updated.tab(id).isEmpty()) tab.close();
        });
    }

    @Override public void selectionChanged(Selection next) {
        Instrument instrument = next == null ? null : next.instrument();
        if (turned) turn(instrument);
        else finder.follow(instrument);
    }

    /** The tab in front begins, or goes on where it was left. */
    private void turn(Instrument instrument) {
        ProductFinderView.Stand before = tab().stand;
        tab().stand = null;
        turned = true;
        // Whoever has just opened it for a search wants to see what that finds.
        if (finder.turnTo(instrument, before)) tab().everything = false;
        turned = false;
        desk.criteria(kind, tab().everything);
        show();
    }

    // ── The two views ───────────────────────────────────────────

    private void choose(boolean everything) {
        tab().everything = everything;
        desk.criteria(kind, everything);
        show();
    }

    /** Before anything else can be looked for, the window may have to ask which share a product belongs to. */
    private boolean everything() {
        return tab().everything && !finder.asksForShare();
    }

    private void show() {
        // While a tab comes to the front it is not clear yet which of the two it shows.
        if (turned && finder.share() != null) return;
        all.setSelected(tab().everything);
        boolean everything = everything();
        if (everything) {
            if (tab().criteria == null) {
                tab().criteria = new CriteriaView(kind, desk, workspace);
                if (seen != null) tab().criteria.like(seen);
            }
            seen = tab().criteria;
        }
        CriteriaView criteria = tab().criteria;
        if (search != null) {
            // The one field stands wherever the window asks for a share.
            if (everything) criteria.offer(search);
            else finder.offer(search);
        }
        if (criteria != null) criteria.follow(finder.share());
        Node wanted = everything ? criteria : finder;
        if (!content.getChildren().equals(List.of(wanted))) content.getChildren().setAll(wanted);
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return finder.titleProperty();
    }

    @Override public List<Node> headerControls() {
        return List.of(all);
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        CheckMenuItem everything = new CheckMenuItem(EVERYTHING);
        everything.setSelected(all.isSelected());
        everything.setOnAction(event -> choose(everything.isSelected()));
        items.add(everything);
        items.addAll(everything() ? tab().criteria.options() : finder.options());
        return items;
    }

    @Override public Presentable presentable() {
        return everything() ? null : finder.presentable();
    }

    /** The window asks for a share itself. */
    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public boolean asksForInstrument() {
        return true;
    }

    @Override public void refresh() {
        if (everything()) tab().criteria.refresh();
        else finder.refresh();
    }

    @Override public void close() {
        if (search != null) search.hide();
        opened.close();
        row.close();
        finder.close();
        tabs.values().forEach(Tab::close);
    }
}
