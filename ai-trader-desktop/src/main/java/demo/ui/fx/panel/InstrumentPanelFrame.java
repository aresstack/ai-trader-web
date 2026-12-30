package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.BrokerAccess;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableMap;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What every window that shows an instrument has in common (chart, quotes, venues, depth, Time &amp; Sales,
 * company, analysts, news …): the title with the chain and the code that turns into the search
 * ({@link InstrumentTitle}), an empty area for a panel without an instrument, and a drop target for instruments
 * dragged from watchlists, searches, index members, the depot and the derivative finders.
 *
 * <p>Every choice becomes {@link WorkspaceCommand.AssignInstrument} for this panel: it changes this window, or
 * all windows of its colour, and unlinks a window that followed another one. The wrapped panel only reacts to
 * {@link #selectionChanged(Selection)}.
 */
final class InstrumentPanelFrame implements WorkspacePanel {
    static final String SEARCH_HINT = "Instrument für dieses Fenster suchen, Enter nimmt den besten Treffer. "
            + "Es lässt sich auch aus Watchlist, Suche, Index, Depot oder Finder hierher ziehen.";
    static final String WAITING_HINT = "Wird geladen, sobald die Verbindung steht.";

    private final WorkspacePanel panel;
    private final FxWorkspace workspace;
    private final MarketOverview overview;
    private final StackPane root = new StackPane();
    private final VBox empty = new VBox(10);
    private final Label heading = new Label();
    private final Label hint = new Label(WAITING_HINT);
    /** The window waits for the connection; the login is one click away, right where the user looks. */
    private final StackPane login = new StackPane(AccessHint.of(BrokerAccess.ID, ""));
    private final InstrumentTitle lead;
    /** The instrument by its name and the kind of window; the bar itself shows the code instead of the name. */
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper();
    private final ReadOnlyStringWrapper name;
    private final WatchlistStar star;
    private final ContextMenu chartMenu = new ContextMenu();
    private PanelState state;
    private Selection selection;

    InstrumentPanelFrame(WorkspacePanel panel, PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.panel = panel;
        this.state = state;
        this.workspace = workspace;
        root.getStyleClass().add("instrument-panel");
        root.setId("instrument-panel-" + state.panelId());
        heading.getStyleClass().add("heading");
        hint.getStyleClass().add("placeholder");
        hint.setWrapText(true);
        hint.setMaxWidth(360);
        hint.setAlignment(Pos.CENTER);
        hint.setTextAlignment(TextAlignment.CENTER);
        login.setMaxWidth(Region.USE_PREF_SIZE);
        empty.getChildren().addAll(heading, hint, login);
        empty.setAlignment(Pos.CENTER);
        empty.getStyleClass().add("instrument-empty-state");
        empty.setId("instrument-empty-" + state.panelId());
        root.getChildren().addAll(panel.node(), empty);

        CompactInstrumentSearch search = new CompactInstrumentSearch(context.overview(), context.worker(), "instrument-search-" + state.panelId());
        search.field().setTooltip(new Tooltip(SEARCH_HINT));
        overview = context.overview();
        name = new ReadOnlyStringWrapper(state.kind().label());
        lead = new InstrumentTitle(new WindowChain(state, workspace, overview::asKnown), new ScopeChips(state, workspace, panel.outOfScope()),
                search, overview::asKnown, context.research().findOr(ProductLinks.class, ProductLinks.none()),
                instrument -> assign(InstrumentTransfer.of(instrument)));
        lead.code().setId("instrument-code-" + state.panelId());
        lead.chips().text().addListener((observable, before, text) -> showTitle());

        star = new WatchlistStar(context, workspace, state.panelId(), () -> this.state.selectionGroup());
        if (state.kind() == PanelKind.CHART) {
            // Right-click on the chart area, wherever the chart itself has no menu of its own (drawings, buttons).
            root.setOnContextMenuRequested(event -> {
                if (selection == null || !(event.getTarget() instanceof javafx.scene.canvas.Canvas)) return;
                chartMenu.getItems().setAll(star.menuItem());
                chartMenu.show(root, event.getScreenX(), event.getScreenY());
                event.consume();
            });
        }

        InstrumentDrag.target(root, this::assign);
        showInstrument();
    }

    WatchlistStar star() {
        return star;
    }

    InstrumentTitle lead() {
        return lead;
    }

    /** Drop or search result: this window takes the instrument, or all windows of its colour. */
    void assign(InstrumentTransfer transfer) {
        // The title names it at once; until its venue is known the window still shows the one before.
        if (transfer.resolved()) lead.show(transfer.instrument());
        workspace.execute(new WorkspaceCommand.AssignInstrument(state.panelId(), transfer.instrument(), transfer.listing(),
                transfer.resolved() ? null : transfer.instrumentId())).whenComplete((result, failure) -> Platform.runLater(this::showInstrument));
    }

    WorkspacePanel wrapped() {
        return panel;
    }

    boolean emptyStateShown() {
        return empty.isVisible();
    }

    /** What stands in the empty window: the name of the instrument it waits for, else nothing. */
    String emptyHeading() {
        return heading.isVisible() ? heading.getText() : "";
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public Node titleLead() {
        return lead;
    }

    @Override public ObservableValue<String> titleName() {
        return name.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        items.add(star.menuItem());
        List<MenuItem> own = panel.options();
        if (!own.isEmpty()) {
            items.add(new SeparatorMenuItem());
            items.addAll(own);
        }
        return items;
    }

    @Override public List<Node> headerControls() {
        List<Node> controls = new ArrayList<>();
        if (state.kind() == PanelKind.CHART) controls.add(star.button());
        controls.addAll(panel.headerControls());
        return controls;
    }

    @Override public void refresh() {
        panel.refresh();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        lead.apply(updated);
        panel.apply(updated);
        showInstrument();
    }

    @Override public void selectionChanged(Selection selected) {
        selection = selected;
        star.selectionChanged(selected);
        panel.selectionChanged(selected);
        showInstrument();
    }

    /** For a window whose content can also be narrowed, such as the news. */
    @Override public void scopeChanged(MarketScope scope) {
        panel.scopeChanged(scope);
        lead.chips().show(scope);
    }

    @Override public ObservableMap<MarketScope.Part, String> outOfScope() {
        return panel.outOfScope();
    }

    /** Names the instrument, also one the window still waits for after a start before the login. */
    private void showInstrument() {
        lead.show(instrument());
        showTitle();
        showEmptyState();
    }

    private Instrument instrument() {
        return selection != null ? selection.instrument() : workspace.instrument(state.selectionGroup()).orElse(null);
    }

    private void showTitle() {
        Instrument instrument = instrument();
        title.set(WindowTitle.text(Stream.of(instrument == null ? "" : overview.commonName(instrument), lead.chips().text().get())
                .filter(part -> !part.isEmpty()).collect(Collectors.joining(", ")), name.get()));
    }

    /** A panel that still works without an instrument (news) shows its content instead. */
    private void showEmptyState() {
        // A panel that still shows the last state of the instrument it waits for stays visible.
        boolean show = selection == null && panel.needsInstrument() && !panel.showsLastState();
        empty.setVisible(show);
        empty.setManaged(show);
        if (!show) return;
        // Nothing to say: the search in the title waits for a name. Only a window restored before the login
        // tells which instrument it is going to show.
        var waiting = workspace.pendingSelection(state.selectionGroup());
        heading.setText(waiting.map(reference -> reference.instrumentName()).orElse(""));
        heading.setVisible(waiting.isPresent());
        hint.setVisible(waiting.isPresent());
        login.setVisible(waiting.isPresent());
    }

    /** The user opened the window; without an instrument to show, the next thing is to name one. */
    @Override public void opened() {
        if (lead.code().instrument() == null) lead.choose();
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return panel.presentable();
    }

    @Override public boolean needsInstrument() {
        return panel.needsInstrument();
    }

    @Override public void close() {
        lead.close();
        chartMenu.hide();
        star.close();
        panel.close();
    }
}
