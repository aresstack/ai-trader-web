package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.research.product.UnderlyingQuestion;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.BrokerAccess;
import demo.ui.fx.ui.PanelHeader;
import demo.ui.fx.ui.TabStrip;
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
import javafx.scene.layout.BorderPane;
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
 *
 * <p>With a warrant or a certificate chosen, a window about the company gets the share behind it, see
 * {@link ShownInstrument}; the title names both.
 */
final class InstrumentPanelFrame implements WorkspacePanel {
    static final String SEARCH_HINT = "Wertpapier für dieses Fenster suchen, Enter nimmt den besten Treffer. "
            + "Es lässt sich auch aus Watchlist, Suche, Index oder Depot hierher ziehen.";
    static final String WAITING_HINT = Offline.LATER;
    static final String LOOKING_UP = "Der Basiswert wird nachgeschlagen.";
    private static final double QUESTION_WIDTH = 320;

    private final WorkspacePanel panel;
    private final FxWorkspace workspace;
    private final MarketOverview overview;
    private final DesktopContext context;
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
    /** What the panel tells about: the instrument chosen, or the share behind it. */
    private final ShownInstrument shown;
    /** What is behind the product chosen, asked where only the user can tell. */
    private final UnderlyingQuestion question;
    /** Between the prices of the share and those of the product itself; only in a chart, and only for a product. */
    private final ProductSwap swap = new ProductSwap(this::changePrices);
    private final ContextMenu chartMenu = new ContextMenu();
    private PanelState state;
    private Selection selection;

    InstrumentPanelFrame(WorkspacePanel panel, PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.panel = panel;
        this.state = state;
        this.workspace = workspace;
        this.context = context;
        root.getStyleClass().add("instrument-panel");
        root.setId("instrument-panel-" + state.panelId());
        heading.getStyleClass().add("heading");
        hint.getStyleClass().add("placeholder");
        hint.setWrapText(true);
        hint.setMaxWidth(360);
        hint.setAlignment(Pos.CENTER);
        hint.setTextAlignment(TextAlignment.CENTER);
        login.setMaxWidth(Region.USE_PREF_SIZE);
        empty.setAlignment(Pos.CENTER);
        empty.getStyleClass().add("instrument-empty-state");
        empty.setId("instrument-empty-" + state.panelId());
        ProductLinks links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        question = new UnderlyingQuestion(links, context.overview(), context.worker(), "underlying-" + state.panelId());
        // A chart has the prices of the product under the question, the other windows have nothing without the answer.
        BorderPane content = new BorderPane(panel.node());
        empty.getChildren().addAll(heading, hint, login);
        question.setMaxWidth(QUESTION_WIDTH);
        if (state.kind().choosesUnderlying()) content.setTop(question);
        else {
            question.setAlignment(Pos.CENTER);
            empty.getChildren().add(question);
        }
        root.getChildren().addAll(content, empty);

        CompactInstrumentSearch search = new CompactInstrumentSearch(context.overview(), context.worker(), "instrument-search-" + state.panelId());
        search.field().setTooltip(new Tooltip(SEARCH_HINT));
        overview = context.overview();
        name = new ReadOnlyStringWrapper(state.label());
        lead = new InstrumentTitle(new WindowChain(state, workspace, overview::asKnown), new ScopeChips(state, workspace, panel.outOfScope()),
                search, overview::asKnown, links, instrument -> assign(InstrumentTransfer.of(instrument)));
        lead.code().setId("instrument-code-" + state.panelId());
        lead.chips().text().addListener((observable, before, text) -> showTitle());
        if (panel.aboutInstrument() != null) panel.aboutInstrument().addListener((observable, before, about) -> showInstrument());

        star = new WatchlistStar(context, workspace, state.panelId(), () -> this.state.selectionGroup());
        swap.setId("product-swap-" + state.panelId());
        lead.setBeside(swap);
        shown = new ShownInstrument(state, links, panel::selectionChanged, this::showInstrument);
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
        // Of no use where nothing says which instrument it would put there.
        if (lead.named()) items.add(star.menuItem());
        List<MenuItem> own = panel.options();
        if (!own.isEmpty()) {
            if (!items.isEmpty()) items.add(new SeparatorMenuItem());
            items.addAll(own);
        }
        return items;
    }

    @Override public List<Node> headerControls() {
        List<Node> controls = new ArrayList<>();
        if (state.kind() == PanelKind.CHART) controls.add(PanelHeader.alsoInMenu(star.button()));
        controls.addAll(panel.headerControls());
        return controls;
    }

    @Override public Node headerCentre() {
        return panel.headerCentre();
    }

    @Override public List<Node> titleControls() {
        return panel.titleControls();
    }

    @Override public Node titleCard() {
        return panel.titleCard();
    }

    @Override public void refresh() {
        panel.refresh();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        name.set(updated.label());
        lead.apply(updated);
        panel.apply(updated);
        shown.apply(updated);
        showInstrument();
    }

    @Override public void selectionChanged(Selection selected) {
        selection = selected;
        star.selectionChanged(selected);
        shown.choose(selected);
        // Another warrant on the same share: the chart stays, its marks are others.
        if (state.kind() == PanelKind.CHART && shown.behind() != null) context.research().find(PriceLines.class).ifPresent(PriceLines::changed);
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

    @Override public TabStrip tabStrip() {
        return panel.tabStrip();
    }

    @Override public Luggage leave(String tab) {
        return panel.leave(tab);
    }

    @Override public void enter(String tab, Luggage brought) {
        panel.enter(tab, brought);
    }

    @Override public ObservableValue<Boolean> aboutInstrument() {
        return panel.aboutInstrument();
    }

    /** Names the instrument, also one the window still waits for after a start before the login. */
    private void showInstrument() {
        Instrument instrument = instrument();
        shown.expect(instrument);
        lead.setNamed(panel.aboutInstrument() == null || panel.aboutInstrument().getValue());
        lead.show(instrument);
        String behind = behind();
        lead.about(behind, behind.isEmpty() ? "" : behind + ", Basiswert von " + ProductText.brief(shown.link()));
        showTitle();
        question.show(shown.open() ? shown.link() : null);
        if (state.kind().choosesUnderlying()) swap.show(shown.product() ? shown.link() : null, state.showsUnderlying());
        showEmptyState();
    }

    private Instrument instrument() {
        return selection != null ? selection.instrument() : workspace.instrument(state.selectionGroup()).orElse(null);
    }

    /** The name of the share behind the product while the window shows that one, else nothing. */
    private String behind() {
        return shown.behind() == null || !lead.named() ? "" : overview.commonName(shown.behind());
    }

    private void showTitle() {
        Instrument instrument = lead.named() ? instrument() : null;
        title.set(WindowTitle.text(Stream.of(instrument == null ? "" : overview.commonName(instrument), lead.chips().text().get())
                .filter(part -> !part.isEmpty()).collect(Collectors.joining(", ")), WindowTitle.about(name.get(), behind())));
    }

    /** In a chart the user changes between the prices of the share and those of the product. */
    private void changePrices() {
        workspace.execute(WorkspaceCommand.ConfigureChart.productPrices(state.panelId(), state.showsUnderlying()));
    }

    /** A panel that still works without an instrument (news) shows its content instead. */
    private void showEmptyState() {
        // What the window shows without the instrument does not have to wait for it.
        boolean asks = lead.named() && shown.open() && !state.kind().choosesUnderlying(), looks = lead.named() && shown.waiting();
        var waiting = workspace.pendingSelection(state.selectionGroup());
        // A panel that still shows the last state of the instrument it waits for stays visible.
        boolean nothing = panel.needsInstrument() ? !panel.showsLastState() : panel.asksForInstrument() && waiting.isPresent();
        boolean show = asks || looks || selection == null && nothing;
        empty.setVisible(show);
        empty.setManaged(show);
        if (!show) return;
        login.setManaged(!asks);
        if (asks || looks) {
            boolean connected = context.connection().stateProperty().get() == ConnectionController.State.CONNECTED;
            heading.setText(overview.commonName(selection.instrument()));
            heading.setVisible(true);
            hint.setText(asks ? "Worauf bezieht sich " + ProductText.product(shown.link()) + "?" : connected ? LOOKING_UP : WAITING_HINT);
            hint.setVisible(true);
            login.setVisible(!asks && !connected);
            return;
        }
        hint.setText(WAITING_HINT);
        // Nothing to say: the search in the title waits for a name. Only a window restored before the login
        // tells which instrument it is going to show.
        heading.setText(waiting.map(reference -> reference.instrumentName()).orElse(""));
        heading.setVisible(waiting.isPresent());
        hint.setVisible(waiting.isPresent());
        login.setVisible(waiting.isPresent());
    }

    /** The user opened the window; without an instrument to show, the next thing is to name one. */
    @Override public void opened() {
        if (lead.named() && lead.code().instrument() == null) lead.choose();
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return panel.presentable();
    }

    @Override public boolean needsInstrument() {
        return panel.needsInstrument();
    }

    @Override public void close() {
        shown.close();
        question.close();
        lead.close();
        chartMenu.hide();
        star.close();
        panel.close();
    }
}
