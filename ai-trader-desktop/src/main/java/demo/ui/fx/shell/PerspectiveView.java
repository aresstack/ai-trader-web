package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.toolwindow.ToolHeader;
import demo.ui.fx.toolwindow.ToolLayoutState;
import demo.ui.fx.toolwindow.ToolPlacement;
import demo.ui.fx.toolwindow.ToolWindow;
import demo.ui.fx.toolwindow.ToolWindowLayout;
import demo.ui.fx.toolwindow.ToolWindowModel;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * One perspective on screen. All panels live in one {@link PanelRegistry}; the tool-window
 * frame shows those placed in a slot, the {@link PanelHost} those floating in the centre. The
 * tool model mirrors the workspace's arrangement; user changes go back as commands so
 * assistants see the same state.
 */
public final class PerspectiveView extends StackPane implements AutoCloseable {
    private final FxWorkspace workspace;
    private final ToolWindowModel model = new ToolWindowModel();
    private final PanelRegistry registry;
    private final ToolWindowLayout layout;
    private final PanelHost panels;
    private final TabMenu tabs;
    private final Subscription events;
    private final Runnable modelListener;
    private final Runnable sizeListener;
    private boolean applying;
    /** The whole desk is being set up, not a single window opened by the user: its windows come one after another. */
    private boolean settingUp = true;

    /** @param shortcuts the keys of the program; gives null as long as there are none */
    public PerspectiveView(DesktopContext context, FxWorkspace workspace, Supplier<FxShortcuts> shortcuts) {
        this.workspace = workspace;
        registry = new PanelRegistry(workspace, new PanelFactory(context));
        panels = new PanelHost(workspace, registry);
        tabs = new TabMenu(workspace, registry, panels, shortcuts);
        panels.setTabs(tabs);
        syncTools(workspace.state());
        layout = new ToolWindowLayout(model, panels, id -> workspace.execute(new WorkspaceCommand.MoveTool(id, ToolArrangement.CENTER, 0)),
                this::inTurn);
        settingUp = false;
        // A side window has the focus like one in the centre: the linked windows can follow it too.
        layout.setOnWorkedIn(id -> workspace.execute(new WorkspaceCommand.FocusPanel(id)));
        // Central windows and minimized ones dock through the same command as a rail drag.
        layout.setOnExternalDrop((id, placement, index) ->
                workspace.execute(new WorkspaceCommand.MoveTool(id, placement.name(), index)));
        DropTargets targets = new DropTargets(workspace, registry, panels, layout);
        panels.setCarried(targets::carried);
        TabDrag drag = new TabDrag(targets);
        registry.setOnTabs((id, row) -> {
            drag.watch(id, row);
            row.setMoves(tab -> tabs.ofTab(id, tab));
        });
        getChildren().add(layout);
        events = workspace.onEvent(this::onEvent);
        modelListener = model.onChange(ignored -> publish());
        sizeListener = model.onResize(ignored -> publish());
    }

    public FxWorkspace workspace() {
        return workspace;
    }

    public ToolWindowLayout toolLayout() {
        return layout;
    }

    public PanelHost panels() {
        return panels;
    }

    /** What can be done with the tabs of the windows besides pulling them. */
    public TabMenu tabs() {
        return tabs;
    }

    public ToolWindowModel tools() {
        return model;
    }

    public PanelRegistry registry() {
        return registry;
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.ToolsChanged changed -> syncTools(workspace.state());
            case WorkspaceEvent.PanelOpened opened -> {
                syncTools(workspace.state());
                // Once the frame around it has its place as well.
                javafx.application.Platform.runLater(() -> registry.existing(opened.panel().panelId()).ifPresent(WorkspacePanel::opened));
            }
            case WorkspaceEvent.PanelClosed closed -> syncTools(workspace.state());
            // Where only one view is left the window goes by the name of that one.
            case WorkspaceEvent.PanelConfigured configured -> name(configured.panel());
            case WorkspaceEvent.LayoutReplaced replaced -> {
                settingUp = true;
                try {
                    syncTools(replaced.state());
                } finally {
                    settingUp = false;
                }
            }
            default -> { }
        }
    }

    /** Builds the windows whose turn has not come yet, for whoever needs the whole desk at once. */
    public void complete() {
        registry.queue().all();
    }

    /** A window in a side column: at once for the user who opens it, in its turn when the whole desk is set up. */
    private void inTurn(String id, Runnable build) {
        WindowQueue queue = registry.queue();
        if (settingUp || queue.contains(id)) queue.add(id, WindowQueue.Turn.SIDE, build);
        else build.run();
    }

    /** Register a tool window for every slot panel, drop the others, then apply the arrangement. */
    private void syncTools(WorkspaceState state) {
        applying = true;
        try {
            List<String> slotted = state.panels().stream().map(PanelState::panelId)
                    .filter(id -> !state.inCenter(id)).toList();
            for (ToolWindow tool : model.tools()) {
                if (!slotted.contains(tool.id())) model.unregister(tool.id());
            }
            for (PanelState panel : state.panels()) {
                name(panel);
                if (state.inCenter(panel.panelId()) || model.tool(panel.panelId()).isPresent()) continue;
                model.register(new ToolWindow(panel.panelId(), panel.label(), icon(panel.face()),
                        ToolPlacement.valueOf(state.placement(panel.panelId())),
                        () -> {
                            var node = registry.panel(registry.state(panel.panelId())).node();
                            PanelRegistry.detach(node);
                            return node;
                        },
                        () -> options(panel.panelId()),
                        () -> header(registry.panel(registry.state(panel.panelId())), panel.kind())));
            }
            ToolLayoutState target = ToolArrangementBridge.toLayout(state.tools());
            if (!target.equals(model.capture())) model.apply(target);
        } finally {
            applying = false;
        }
    }

    private void name(PanelState panel) {
        model.rename(panel.panelId(), panel.label(), icon(panel.face()));
    }

    /** The menu of a side window. Its bar has no button to read everything anew, so the menu begins with that. */
    private List<MenuItem> options(String panelId) {
        WorkspacePanel panel = registry.panel(registry.state(panelId));
        MenuItem refresh = new MenuItem("Aktualisieren");
        refresh.setOnAction(event -> panel.refresh());
        List<MenuItem> options = new ArrayList<>(List.of(refresh, new SeparatorMenuItem()));
        options.addAll(panel.options());
        List<MenuItem> moves = tabs.ofWindow(panelId);
        if (!moves.isEmpty()) options.add(new SeparatorMenuItem());
        options.addAll(moves);
        demo.ui.fx.research.school.SchoolHelp.addTo(options, registry.state(panelId).entry());
        return options;
    }

    /** What a panel puts into the bar of its side window; null for the plain name. */
    private static ToolHeader header(WorkspacePanel panel, PanelKind kind) {
        if (panel.headerCentre() != null) {
            return new ToolHeader(panel.titleName(), panel.titleLead(), panel.titleControls(), panel.headerCentre(), panel.headerControls(), panel::titleCard);
        }
        return new ToolHeader(new ReadOnlyStringWrapper(kind.label()), panel.titleLead(), List.of(), null, panel.headerControls(), panel::titleCard);
    }

    public static String icon(PanelKind kind) {
        return switch (kind) {
            case CHART -> Icons.CANDLES;
            case QUOTE -> Icons.INDEX;
            case NEWS -> Icons.NEWS;
            case PORTFOLIO -> Icons.BRIEFCASE;
            case WATCHLIST -> Icons.STAR;
            case SEARCH -> Icons.SEARCH;
            case ORDER -> Icons.TICKET;
            case ASSISTANT -> Icons.CHAT;
            case ORDERS -> Icons.LIST;
            case TIMEFRAMES -> Icons.LAYERS;
            case INDICES -> Icons.INDEX;
            case EXCHANGES -> Icons.EXCHANGE;
            case TIME_AND_SALES -> Icons.CLOCK;
            case DEPTH -> Icons.LIST;
            case COMPANY -> Icons.BUILDING;
            case ANALYSTS -> Icons.ANALYST;
            case FUNDAMENTAL_CHART -> Icons.INDICATORS;
            case WARRANTS -> Icons.WARRANT;
            case CERTIFICATES -> Icons.CERTIFICATE;
            case PRODUCT_COMPARISON -> Icons.LAYERS;
            case WORLD -> Icons.GLOBE;
            case WHITEBOARD -> Icons.WHITEBOARD;
            case SCREENER, SECTORS, MARKET_MAP, EVENT_CALENDAR, ETF_SCREENER, INSIDER_TRADES, QUOTE_SOURCES,
                 STOCK_BRIEFING, INSIGHT, DATA_SOURCES, TODAY, ALERTS, PULLBACKS, IDEAS, JOURNAL, HIT_RATES, LAB, SCHOOL, VOLATILITY ->
                    demo.ui.fx.research.ResearchPanels.icon(kind);
            default -> demo.ui.fx.trading.TradingPanels.icon(kind);
        };
    }

    /** Report drag-and-drop, toggles and divider moves as one arrangement command. */
    private void publish() {
        if (applying) return;
        ToolArrangement arrangement = ToolArrangementBridge.toArrangement(model.capture());
        if (!arrangement.equals(workspace.state().tools())) {
            workspace.execute(new WorkspaceCommand.ArrangeTools(arrangement));
        }
    }

    @Override public void close() {
        events.close();
        modelListener.run();
        sizeListener.run();
        panels.closeAll();
        registry.close();
    }
}
