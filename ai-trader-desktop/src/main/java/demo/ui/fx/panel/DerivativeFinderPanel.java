package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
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
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;

/**
 * The window for warrants or for certificates: the search by what the user expects of a share, and behind "Alle
 * Kriterien" every field of the provider's own finder. Both are about the security of the window; for a warrant that is
 * the share behind it.
 */
final class DerivativeFinderPanel implements WorkspacePanel {
    private static final String EVERYTHING = "Alle Kriterien";

    private final FinderKind kind;
    private final FxWorkspace workspace;
    private final FinderDesk desk;
    private final StackPane root = new StackPane();
    private final ToggleIconButton all = PanelHeader.alsoInMenu(new ToggleIconButton(Icons.FILTER, EVERYTHING));
    private final ProductFinderView finder;
    private CompactInstrumentSearch search;
    private CriteriaView criteria;

    DerivativeFinderPanel(PanelState state, FinderKind kind, FinderDesk desk, DesktopContext context, FxWorkspace workspace) {
        this.kind = kind;
        this.desk = desk;
        this.workspace = workspace;
        finder = new ProductFinderView(kind, desk, workspace, state.panelId());
        root.setMinSize(0, 0);
        if (context.overview() != null) {
            search = new CompactInstrumentSearch(context.overview(), context.worker(), "finder-share-" + state.panelId());
            search.setMaxWidth(360);
            search.setOnChosen(instrument -> workspace.execute(WorkspaceCommand.AssignInstrument.of(state.panelId(), instrument, null)));
        }
        finder.setOnShare(this::show);
        all.setId("finder-all-criteria");
        AdvisorMay.press(all);
        all.setSelected(desk.criteria(kind));
        all.setOnAction(event -> choose(all.isSelected()));
        show();
    }

    private void choose(boolean everything) {
        desk.criteria(kind, everything);
        all.setSelected(everything);
        show();
    }

    /** Before anything else can be looked for, the window may have to ask which share a product belongs to. */
    private boolean everything() {
        return all.isSelected() && !finder.asksForShare();
    }

    private void show() {
        boolean everything = everything();
        // The form is read from the provider only once somebody wants to see it.
        if (everything && criteria == null) criteria = new CriteriaView(kind, desk, workspace);
        if (search != null) {
            // The one field stands wherever the window asks for a share.
            if (everything) criteria.offer(search);
            else finder.offer(search);
        }
        if (criteria != null) criteria.follow(finder.share());
        Node wanted = everything ? criteria : finder;
        if (!root.getChildren().equals(List.of(wanted))) root.getChildren().setAll(wanted);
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
        items.addAll(everything() ? criteria.options() : finder.options());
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
        if (everything()) criteria.refresh();
        else finder.refresh();
    }

    @Override public void apply(PanelState updated) {
    }

    @Override public void selectionChanged(Selection next) {
        finder.follow(next == null ? null : next.instrument());
    }

    @Override public void close() {
        if (search != null) search.hide();
        finder.close();
        if (criteria != null) criteria.close();
    }
}
