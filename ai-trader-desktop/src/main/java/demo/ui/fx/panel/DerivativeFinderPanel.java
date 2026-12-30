package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.informer.DerivativeFinderView;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.research.finder.ProductFinderView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The window for warrants or for certificates: the search by what the user expects of a share, and behind "Alle
 * Kriterien" every field of the provider's own finder. Both are about the security of the window; for a warrant that is
 * the share behind it.
 */
final class DerivativeFinderPanel implements WorkspacePanel {
    private final FinderKind kind;
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Optional<FinderDesk> desk;
    private final ReadOnlyStringWrapper title;
    private final StackPane root = new StackPane();
    private final ToggleIconButton all = new ToggleIconButton(Icons.FILTER, "Alle Kriterien");
    private final ProductFinderView finder;
    private CompactInstrumentSearch search;
    private DerivativeFinderView criteria;
    private Selection selection;

    DerivativeFinderPanel(PanelState state, FinderKind kind, DesktopContext context, FxWorkspace workspace) {
        this.kind = kind;
        this.context = context;
        this.workspace = workspace;
        title = new ReadOnlyStringWrapper(kind.label());
        // Without the search service there is only the provider's form.
        desk = context.research().find(FinderDesk.class);
        finder = desk.map(shared -> new ProductFinderView(kind, shared, workspace, state.panelId())).orElse(null);
        root.setMinSize(0, 0);
        all.setId("finder-all-criteria");
        AdvisorMay.press(all);
        if (finder == null) {
            show(true);
            return;
        }
        if (context.overview() != null) {
            search = new CompactInstrumentSearch(context.overview(), context.worker(), "finder-share-" + state.panelId());
            search.setMaxWidth(360);
            search.setOnChosen(instrument -> workspace.execute(WorkspaceCommand.AssignInstrument.of(state.panelId(), instrument, null)));
            finder.offer(search);
        }
        finder.titleProperty().addListener((observable, before, now) -> retitle());
        all.setSelected(desk.get().criteria(kind));
        all.setOnAction(event -> choose(all.isSelected()));
        show(all.isSelected());
    }

    private void choose(boolean everything) {
        desk.ifPresent(shared -> shared.criteria(kind, everything));
        all.setSelected(everything);
        show(everything);
    }

    private void show(boolean everything) {
        if (everything && criteria == null) {
            // The form is read from the provider only once somebody wants to see it.
            criteria = new DerivativeFinderView(kind, context, workspace);
            criteria.titleProperty().addListener((observable, before, now) -> retitle());
            follow();
        }
        root.getChildren().setAll(everything ? criteria : finder);
        retitle();
    }

    private void retitle() {
        boolean everything = root.getChildren().contains(criteria);
        title.set((everything ? criteria.titleProperty() : finder.titleProperty()).getValue());
    }

    private void follow() {
        if (criteria != null && selection != null) criteria.followSelection(underlying());
    }

    /** The provider's form asks for the underlying, whatever product the window stands on. */
    private Instrument underlying() {
        return desk.map(shared -> shared.underlying(selection.instrument())).orElse(selection.instrument());
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<Node> headerControls() {
        return finder == null ? List.of() : List.of(all);
    }

    @Override public List<MenuItem> options() {
        if (finder == null) return List.of();
        List<MenuItem> items = new ArrayList<>();
        CheckMenuItem everything = new CheckMenuItem("Alle Kriterien");
        everything.setSelected(all.isSelected());
        everything.setOnAction(event -> choose(everything.isSelected()));
        items.add(everything);
        items.addAll(finder.options());
        return items;
    }

    @Override public Presentable presentable() {
        return finder == null || all.isSelected() ? null : finder.presentable();
    }

    /** The window asks for a share itself: the provider's form also works without one. */
    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        if (finder != null && !all.isSelected()) finder.refresh();
    }

    @Override public void apply(PanelState updated) {
    }

    @Override public void selectionChanged(Selection next) {
        selection = next;
        if (finder != null) finder.follow(next == null ? null : next.instrument());
        follow();
    }

    @Override public void close() {
        if (search != null) search.hide();
        if (finder != null) finder.close();
        if (criteria != null) criteria.close();
    }
}
