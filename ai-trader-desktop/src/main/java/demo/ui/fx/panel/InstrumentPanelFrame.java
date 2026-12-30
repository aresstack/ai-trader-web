package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.BrokerAccess;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ObservableValue;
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
import javafx.stage.Popup;

import java.util.ArrayList;
import java.util.List;

/**
 * The one instrument choice of every instrument-bound panel (chart, quotes, venues, depth,
 * Time &amp; Sales, company, analysts, news): a compact search, an empty state for a panel without
 * an instrument, and a drop target for instruments dragged from watchlists, searches, index
 * members, the depot and the derivative finders.
 *
 * <p>Every choice becomes {@link WorkspaceCommand.AssignInstrument} for this panel, so it changes
 * this window only, or the group the window is explicitly linked to. The wrapped panel keeps
 * reacting to {@link #selectionChanged(Selection)} exactly as before.
 */
final class InstrumentPanelFrame implements WorkspacePanel {
    static final String EMPTY_HINT = "Instrument suchen oder aus Watchlist, Suche, Index, Depot oder Finder hierher ziehen.";
    static final String EMPTY_HEADING = "Kein Instrument ausgewählt";
    static final String WAITING_HINT = "Wird geladen, sobald die Verbindung steht.";
    static final String PINNED_TIP = "Festgehalten – Klick: wieder dem aktiven Fenster folgen";

    private final WorkspacePanel panel;
    private final FxWorkspace workspace;
    private final StackPane root = new StackPane();
    private final VBox empty = new VBox(10);
    private final Label heading = new Label(EMPTY_HEADING);
    private final Label hint = new Label(EMPTY_HINT);
    /** The window waits for the connection; the login is one click away, right where the user looks. */
    private final StackPane login = new StackPane(AccessHint.of(BrokerAccess.ID, ""));
    private final CompactInstrumentSearch emptySearch;
    private final CompactInstrumentSearch headerSearch;
    private final Popup headerPopup = new Popup();
    private final IconButton chooseButton = new IconButton(Icons.SEARCH, "Instrument wählen");
    /** Shown only on a pinned side window: one click lets it follow the focused window again. */
    private final IconButton pinButton = new IconButton(Icons.PIN, PINNED_TIP);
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
        hint.setAlignment(Pos.CENTER);
        hint.setTextAlignment(TextAlignment.CENTER);
        // The usage hint lives in the tooltip; the window itself shows only the state and the search.
        Tooltip usage = new Tooltip(EMPTY_HINT);
        Tooltip.install(heading, usage);
        emptySearch.field().setTooltip(new Tooltip(EMPTY_HINT));
        login.managedProperty().bind(login.visibleProperty());
        login.setMaxWidth(Region.USE_PREF_SIZE);
        empty.getChildren().addAll(heading, emptySearch, hint, login);
        empty.setAlignment(Pos.CENTER);
        empty.getStyleClass().add("instrument-empty-state");
        empty.setId("instrument-empty-" + state.panelId());
        pinButton.setId("instrument-pinned-" + state.panelId());
        pinButton.getStyleClass().add("instrument-pin");
        pinButton.setOnAction(event -> follow());
        StackPane.setAlignment(pinButton, Pos.TOP_RIGHT);
        root.getChildren().addAll(panel.node(), empty, pinButton);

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
        chooseButton.setId("instrument-choose-" + state.panelId());
        chooseButton.setOnAction(event -> openChooser(chooseButton));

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
        showEmptyState();
    }

    WatchlistStar star() {
        return star;
    }

    /** Drop or search result: only this panel, or its explicitly linked group, takes the instrument. */
    void assign(InstrumentTransfer transfer) {
        workspace.execute(new WorkspaceCommand.AssignInstrument(state.panelId(), transfer.instrument(),
                transfer.listing(), transfer.resolved() ? null : transfer.instrumentId()));
    }

    /** A side window follows the focused central window again. */
    void follow() {
        workspace.execute(new WorkspaceCommand.LinkPanel(state.panelId(), WorkspaceState.FOCUS_GROUP));
    }

    /** A side window with an instrument of its own, chosen by the user. */
    boolean pinned() {
        return !state.linked() && !workspace.state().inCenter(state.panelId());
    }

    boolean pinShown() {
        return pinButton.isVisible();
    }

    /** The search popup next to a node, e.g. the header button or the panel itself in a tool slot. */
    void openChooser(Node anchor) {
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
        return panel.title();
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        MenuItem choose = new MenuItem("Instrument wählen …");
        choose.setOnAction(event -> openChooser(root));
        items.add(choose);
        if (pinned()) {
            MenuItem follow = new MenuItem("Dem aktiven Fenster folgen");
            follow.setOnAction(event -> follow());
            items.add(follow);
        }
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
        controls.add(chooseButton);
        // Next to name and search, where the chart's price is moving to as well.
        if (state.kind() == PanelKind.CHART) controls.add(star.button());
        controls.addAll(panel.headerControls());
        return controls;
    }

    @Override public void refresh() {
        panel.refresh();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        panel.apply(updated);
        showEmptyState();
    }

    @Override public void selectionChanged(Selection selected) {
        selection = selected;
        star.selectionChanged(selected);
        panel.selectionChanged(selected);
        showEmptyState();
    }

    /** A panel that still works without an instrument (news) shows its content instead. */
    private void showEmptyState() {
        boolean pin = pinned();
        pinButton.setVisible(pin);
        pinButton.setManaged(pin);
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
        login.setVisible(waiting.isPresent());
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
        chartMenu.hide();
        star.close();
        emptySearch.hide();
        headerSearch.hide();
        panel.close();
    }
}
