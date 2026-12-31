package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.explorer.SearchExplorer;
import demo.ui.fx.tool.AssistantTool;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Label;

/**
 * Create the one panel instance per panel id, whatever its place. Side and centre share these
 * classes; unknown kinds get an honest placeholder.
 */
public final class PanelFactory {
    private final DesktopContext context;

    public PanelFactory(DesktopContext context) {
        this.context = context;
    }

    /**
     * Instrument-bound kinds all get the same frame: instrument search, empty state and drop
     * target come from {@link InstrumentPanelFrame}, not from each panel. Windows with a list get theirs from
     * {@link ListPanelFrame}. The panel sees the workspace from its own window, so that what the user picks in it
     * goes where the window's chain leads.
     */
    public WorkspacePanel create(PanelState state, FxWorkspace workspace) {
        FxWorkspace own = workspace.in(state.panelId());
        WorkspacePanel content = createContent(state, own);
        WorkspacePanel panel = state.kind().instrumentBound() ? new InstrumentPanelFrame(content, state, context, own)
                : state.kind().linkable() ? new ListPanelFrame(content, state, context.overview(), own) : content;
        own.surround(panel.node());
        return panel;
    }

    private WorkspacePanel createContent(PanelState state, FxWorkspace workspace) {
        return switch (state.kind()) {
            case CHART -> new ChartPanel(state, context, workspace);
            case NEWS -> new NewsPanel(state, context, workspace);
            case QUOTE -> new QuotePanel(state, context, workspace);
            case PORTFOLIO -> new PortfolioPanel(context, workspace);
            case WATCHLIST -> new WatchlistPanel(state, context, workspace);
            case SEARCH -> {
                SearchExplorer explorer = new SearchExplorer(context, workspace);
                yield simple("Suche", explorer.node(), explorer);
            }
            case ORDER -> {
                OrderPanel order = new OrderPanel(context, workspace);
                yield simple("Order", order.node(), order);
            }
            case ASSISTANT -> {
                AssistantTool assistant = new AssistantTool(owner -> context.research().find(demo.ui.fx.settings.SettingsWindow.class)
                        .ifPresent(settings -> settings.show(owner, "advisors")));
                yield new WorkspacePanel() {
                    @Override public Node node() { return assistant.node(); }
                    @Override public ObservableValue<String> title() { return assistant.title(); }
                    @Override public Node headerCentre() { return assistant.headerCentre(); }
                    @Override public java.util.List<Node> headerControls() { return assistant.headerControls(); }
                    @Override public java.util.List<Node> titleControls() { return assistant.titleControls(); }
                    @Override public java.util.List<javafx.scene.control.MenuItem> options() { return assistant.options(); }
                    @Override public void apply(PanelState state) { }
                    @Override public void selectionChanged(Selection selection) { }
                    @Override public void close() { assistant.close(); }
                };
            }
            case ORDERS -> context.orders() == null
                    ? placeholder("Orders", "Eigene Orders sind in dieser Umgebung nicht verfügbar.")
                    : new OrdersPanel(context, workspace);
            case TIMEFRAMES -> new TimeframePanel(context);
            case WORLD -> demo.ui.fx.world.WorldFeature.panel(context, workspace)
                    .orElseGet(() -> placeholder("Weltlage", "Die Weltlage ist in dieser Umgebung nicht verfügbar."));
            // The market overview hosts the research tabs (screener, sectors, map, calendar) once installed.
            case INDICES -> demo.ui.fx.research.ResearchPanels.overview(new demo.ui.fx.research.indexes.IndexesPanel(context, workspace, state.panelId()),
                    state, context, workspace);
            case EXCHANGES -> new ExchangesPanel(state, context, workspace);
            case TIME_AND_SALES -> new TimeAndSalesPanel(state, context, workspace);
            case DEPTH -> new MarketDepthPanel(state, context, workspace);
            case WHITEBOARD -> new demo.ui.fx.whiteboard.WhiteboardPanel();
            case WARRANTS -> products(state, desk -> new DerivativeFinderPanel(state, com.aresstack.aitrader.domain.finder.FinderKind.WARRANTS, desk, context, workspace));
            case CERTIFICATES -> products(state, desk -> new DerivativeFinderPanel(state, com.aresstack.aitrader.domain.finder.FinderKind.CERTIFICATES, desk, context, workspace));
            case PRODUCT_COMPARISON -> products(state, desk -> new ProductComparisonPanel(state, desk, context, workspace));
            // The trading system's panels are built by its own factory.
            case TRADE_PLAN, POSITIONS, STRATEGIES, EVALUATION ->
                    demo.ui.fx.trading.TradingPanels.create(state, context, workspace);
            // The research windows are built from what their features registered.
            case SCREENER, SECTORS, MARKET_MAP, EVENT_CALENDAR, ETF_SCREENER, INSIDER_TRADES, QUOTE_SOURCES,
                 STOCK_BRIEFING, COMPANY, ANALYSTS, FUNDAMENTAL_CHART, INSIGHT, DATA_SOURCES, TODAY, ALERTS, PULLBACKS, IDEAS, JOURNAL, LAB, SCHOOL,
                 VOLATILITY, HIT_RATES ->
                    demo.ui.fx.research.ResearchPanels.create(state, context, workspace);
        };
    }

    /** The windows around the search for products share one desk. */
    private WorkspacePanel products(PanelState state, java.util.function.Function<demo.ui.fx.research.finder.FinderDesk, WorkspacePanel> window) {
        return context.research().find(demo.ui.fx.research.finder.FinderDesk.class).map(window)
                .orElseGet(() -> placeholder(state.kind().label(), "Die Produktsuche ist in dieser Umgebung nicht verfügbar."));
    }

    /** Views that manage their own subscriptions and ignore group selection and settings. */
    private static WorkspacePanel simple(String name, Node node, AutoCloseable closeable) {
        return simple(name, node, closeable, java.util.List::of);
    }

    private static WorkspacePanel simple(String name, Node node, AutoCloseable closeable,
                                         java.util.function.Supplier<java.util.List<javafx.scene.control.MenuItem>> options) {
        ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(name);
        return new WorkspacePanel() {
            @Override public Node node() { return node; }
            @Override public java.util.List<javafx.scene.control.MenuItem> options() { return options.get(); }
            @Override public ObservableValue<String> title() { return title.getReadOnlyProperty(); }
            @Override public void apply(PanelState state) { }
            @Override public void selectionChanged(Selection selection) { }
            @Override public void close() {
                try {
                    closeable.close();
                } catch (Exception ignored) {
                    // Closing is best effort during shutdown.
                }
            }
        };
    }

    private static WorkspacePanel placeholder(String name, String message) {
        ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(name);
        Label label = new Label(message);
        label.getStyleClass().add("placeholder");
        label.setWrapText(true);
        label.setPadding(new javafx.geometry.Insets(12));
        return new WorkspacePanel() {
            @Override public Node node() { return label; }
            @Override public ObservableValue<String> title() { return title.getReadOnlyProperty(); }
            @Override public void apply(PanelState state) { }
            @Override public void selectionChanged(Selection selection) { }
            @Override public void close() { }
        };
    }
}
