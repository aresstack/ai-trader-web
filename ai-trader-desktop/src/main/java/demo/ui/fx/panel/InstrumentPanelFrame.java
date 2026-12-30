package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.ArrayList;
import java.util.List;

/**
 * What every window that shows an instrument has in common (chart, quotes, venues, depth, Time &amp; Sales,
 * company, analysts, news …): the title with chain and code ({@link InstrumentTitle}), the search behind the
 * code, an empty state for a panel without an instrument, and a drop target for instruments dragged from
 * watchlists, searches, index members, the depot and the derivative finders.
 *
 * <p>Every choice becomes {@link WorkspaceCommand.AssignInstrument} for this panel: it changes this window, or
 * all windows of its colour, and unlinks a window that followed another one. The wrapped panel only reacts to
 * {@link #selectionChanged(Selection)}.
 */
final class InstrumentPanelFrame implements WorkspacePanel {
    static final String EMPTY_HINT = "Instrument suchen oder aus Watchlist, Suche, Index, Depot oder Finder hierher ziehen.";
    static final String EMPTY_HEADING = "Kein Instrument ausgewählt";
    static final String WAITING_HINT = "Wird geladen, sobald die Verbindung steht.";

    private final WorkspacePanel panel;
    private final FxWorkspace workspace;
    private final StackPane root = new StackPane();
    private final VBox empty = new VBox(10);
    private final Label heading = new Label(EMPTY_HEADING);
    private final Label hint = new Label(EMPTY_HINT);
    private final CompactInstrumentSearch emptySearch;
    private final CompactInstrumentSearch headerSearch;
    private final Popup headerPopup = new Popup();
    private final InstrumentTitle lead;
    /** The instrument by its name and the kind of window; the bar itself shows the code instead of the name. */
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper();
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
        emptySearch = new CompactInstrumentSearch(context.overview(), context.worker(), "instrument-search-" + state.panelId());
        emptySearch.setOnChosen(instrument -> assign(InstrumentTransfer.of(instrument)));
        emptySearch.setMaxWidth(360);
        heading.getStyleClass().add("heading");
        hint.getStyleClass().add("placeholder");
        hint.setWrapText(true);
        hint.setMaxWidth(360);
        // The usage hint lives in the tooltip; the window itself shows only the state and the search.
        Tooltip usage = new Tooltip(EMPTY_HINT);
        Tooltip.install(heading, usage);
        emptySearch.field().setTooltip(new Tooltip(EMPTY_HINT));
        empty.getChildren().addAll(heading, emptySearch, hint);
        empty.setAlignment(Pos.CENTER);
        empty.getStyleClass().add("instrument-empty-state");
        empty.setId("instrument-empty-" + state.panelId());
        root.getChildren().addAll(panel.node(), empty);

        headerSearch = new CompactInstrumentSearch(context.overview(), context.worker(), "instrument-change-" + state.panelId());
        headerSearch.setOnChosen(instrument -> {
            headerPopup.hide();
            assign(InstrumentTransfer.of(instrument));
        });
        headerSearch.setPrefWidth(320);
        VBox popupContent = new VBox(headerSearch);
        popupContent.getStyleClass().add("search-popup");
        popupContent.setStyle("-fx-padding: 6;");
        headerPopup.getContent().add(popupContent);
        headerPopup.setAutoHide(true);
        lead = new InstrumentTitle(state, workspace, this::openChooser);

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
        workspace.execute(new WorkspaceCommand.AssignInstrument(state.panelId(), transfer.instrument(),
                transfer.listing(), transfer.resolved() ? null : transfer.instrumentId()));
    }

    /** The search under the code in the title, or over the window's content while the title is not on screen. */
    void openChooser() {
        Node anchor = lead.code().getScene() == null ? root : lead.code();
        if (anchor.getScene() == null || anchor.getScene().getWindow() == null) return;
        var bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds == null) return;
        headerPopup.show(anchor, bounds.getMinX(), bounds.getMaxY() + 2);
        headerSearch.focus();
    }

    WorkspacePanel wrapped() {
        return panel;
    }

    boolean emptyStateShown() {
        return empty.isVisible();
    }

    /** What the empty state says: no instrument, or the name of the one the window waits for. */
    String emptyHeading() {
        return heading.getText();
    }

    CompactInstrumentSearch emptySearch() {
        return emptySearch;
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

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        MenuItem choose = new MenuItem("Instrument wählen …");
        choose.setOnAction(event -> openChooser());
        items.add(choose);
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

    /** Names the instrument, also one the window still waits for after a start before the login. */
    private void showInstrument() {
        Instrument instrument = selection != null ? selection.instrument()
                : workspace.instrument(state.selectionGroup()).orElse(null);
        lead.show(instrument);
        title.set(WindowTitle.text(instrument == null ? "" : instrument.name(), state.kind().label()));
        showEmptyState();
    }

    /** A panel that still works without an instrument (news) shows its content instead. */
    private void showEmptyState() {
        // A panel that still shows the last state of the instrument it waits for stays visible.
        boolean show = selection == null && panel.needsInstrument() && !panel.showsLastState();
        empty.setVisible(show);
        empty.setManaged(show);
        if (!show) return;
        // A window restored before the login is not empty: it says which instrument it waits for.
        var waiting = workspace.pendingSelection(state.selectionGroup());
        heading.setText(waiting.map(reference -> reference.instrumentName()).orElse(EMPTY_HEADING));
        hint.setText(waiting.isPresent() ? WAITING_HINT : "");
        hint.setVisible(waiting.isPresent());
        hint.setManaged(waiting.isPresent());
        emptySearch.setVisible(waiting.isEmpty());
        emptySearch.setManaged(waiting.isEmpty());
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return panel.presentable();
    }

    @Override public boolean needsInstrument() {
        return panel.needsInstrument();
    }

    @Override public void close() {
        headerPopup.hide();
        lead.close();
        chartMenu.hide();
        star.close();
        emptySearch.hide();
        headerSearch.hide();
        panel.close();
    }
}
