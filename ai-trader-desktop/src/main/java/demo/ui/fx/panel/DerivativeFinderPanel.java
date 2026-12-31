package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.finder.CriteriaView;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.research.finder.ProductFinderView;
import demo.ui.fx.research.finder.ViewBox;
import demo.ui.fx.ui.TabStrip;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The window for warrants or for certificates. It begins with every product on the share and the filters of the
 * provider's own finder; beside the tabs the user turns to the suggestions for what he expects of the share. Each tab is
 * a search of its own, about its own security; for a warrant that is the share behind it. The tab in front is the window.
 * One that is taken out into another window goes on there where it was ({@link #leave}).
 */
final class DerivativeFinderPanel implements WorkspacePanel {
    /** What one tab has for itself, in whichever window it stands. */
    private static final class Tab implements Luggage {
        private String from = "", name = "";
        private boolean everything;
        /** The user's own choice while somebody shows the search. */
        private boolean before;
        /** Made once somebody wants to see it: the form is read from the provider only then. */
        private CriteriaView criteria;
        /** How the search stood when another tab came to the front; null while there is nothing to go back to. */
        private ProductFinderView.Stand stand;

        Tab(boolean everything) {
            this.everything = everything;
            before = everything;
        }

        @Override public void close() {
            if (criteria != null) criteria.close();
            criteria = null;
        }
    }

    private final String panelId;
    private final FinderKind kind;
    private final FxWorkspace workspace;
    private final FinderDesk desk;
    private final WindowTabs row;
    private final Subscription opened, said;
    private final StackPane content = new StackPane();
    private final BorderPane root = new BorderPane(content);
    private final ViewBox view;
    private final ProductFinderView finder;
    /** By their id. One that was closed stays known: it may come back with "Rückgängig". */
    private final Map<String, Tab> tabs = new HashMap<>();
    private String front;
    /** Whether somebody shows the search, e.g. a lesson; its tabs show the suggestions then. */
    private boolean rehearsed;
    /** A tab has come to the front, the first one of a new window too; what it is about is told next. */
    private boolean turned = true;
    private CompactInstrumentSearch search;
    /** The criteria that were seen last; those of a further tab begin where these stand. */
    private CriteriaView seen;

    DerivativeFinderPanel(PanelState state, FinderKind kind, FinderDesk desk, DesktopContext context, FxWorkspace workspace) {
        panelId = state.panelId();
        this.kind = kind;
        this.desk = desk;
        this.workspace = workspace;
        front = state.tab();
        finder = new ProductFinderView(kind, desk, workspace, state.panelId());
        row = new WindowTabs(state.panelId(), workspace, context);
        row.row().setId("finder-tabs-" + state.panelId());
        view = new ViewBox(kind, chosen -> choose(chosen == ViewBox.View.LIST));
        HBox.setHgrow(row.row(), Priority.ALWAYS);
        HBox top = new HBox(4, row.row(), view);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(0, 8, 0, 0));
        top.setMinWidth(0);
        root.setTop(top);
        root.setMinSize(0, 0);
        content.setMinSize(0, 0);
        if (context.overview() != null) {
            search = new CompactInstrumentSearch(context.overview(), context.worker(), "finder-share-" + state.panelId());
            search.setMaxWidth(360);
            search.setOnChosen(instrument -> workspace.execute(WorkspaceCommand.AssignInstrument.of(state.panelId(), instrument, null)));
        }
        finder.setOnShare(this::show);
        rehearsed = desk.rehearsed();
        said = desk.onChange(this::rehearsed);
        opened = desk.window(state.panelId(), () -> turn(finder.share()));
        show();
    }

    // ── Tabs ────────────────────────────────────────────────────

    /** The one in front; a new one begins with the view the user chose last. */
    private Tab tab() {
        return tabs.computeIfAbsent(front, id -> new Tab(desk.criteria(kind)));
    }

    @Override public void apply(PanelState updated) {
        if (!updated.tab().equals(front)) {
            // One that has left this window has taken along how it stood.
            if (tabs.containsKey(front)) tab().stand = finder.stand();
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
        show();
    }

    // ── From window to window ───────────────────────────────────

    @Override public TabStrip tabStrip() {
        return row.row();
    }

    /** A search goes along as it is: both views, what is filled in and chosen in them, and the rows that are there. */
    @Override public Luggage leave(String id) {
        Tab tab = tabs.remove(id);
        if (tab == null) return null;
        if (id.equals(front)) tab.stand = finder.stand();
        if (seen != null && seen == tab.criteria) seen = null;
        tab.from = panelId;
        tab.name = id;
        return tab;
    }

    @Override public void enter(String id, Luggage brought) {
        if (!(brought instanceof Tab tab)) {
            brought.close();
            return;
        }
        Tab empty = tabs.put(id, tab);
        if (empty != null) {
            if (seen != null && seen == empty.criteria) seen = null;
            empty.close();
        }
        desk.moved(kind, tab.from, tab.name, panelId, id);
        if (id.equals(front)) show();
    }

    /** Whoever shows the search begins to, or leaves it to the user again. */
    private void rehearsed() {
        if (rehearsed == desk.rehearsed()) return;
        rehearsed = desk.rehearsed();
        tabs.values().forEach(tab -> {
            if (rehearsed) tab.before = tab.everything;
            tab.everything = !rehearsed && tab.before;
        });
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
        view.show(tab().everything ? ViewBox.View.LIST : ViewBox.View.SUGGESTIONS);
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

    @Override public List<MenuItem> options() {
        return everything() ? tab().criteria.options() : finder.options();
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
        said.close();
        row.close();
        finder.close();
        tabs.values().forEach(Tab::close);
    }
}
