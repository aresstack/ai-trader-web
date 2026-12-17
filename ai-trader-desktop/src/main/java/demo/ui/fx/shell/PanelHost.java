package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.scene.control.ContextMenu;
import demo.ui.fx.window.DockPane;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Central area: the free-floating, snapping, resizable, dockable panel windows of the
 * original application, now fed by the perspective's state. Geometry, docking and focus
 * travel through commands so every client sees the same arrangement.
 */
public final class PanelHost extends DockPane {
    private final FxWorkspace workspace;
    private final PanelFactory factory;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Subscription events;

    private record Entry(DockWidget widget, WorkspacePanel panel, PanelState state, IconButton link) { }

    public PanelHost(FxWorkspace workspace, PanelFactory factory) {
        this.workspace = workspace;
        this.factory = factory;
        getStyleClass().add("workspace-area");
        events = workspace.onEvent(this::onEvent);
        sync(workspace.state());
        widthProperty().addListener((observable, oldValue, value) -> entries.values().forEach(entry -> entry.widget().fillParent()));
        heightProperty().addListener((observable, oldValue, value) -> entries.values().forEach(entry -> entry.widget().fillParent()));
    }

    public int openPanelCount() {
        return entries.size();
    }

    public Node panelNode(String panelId) {
        Entry entry = entries.get(panelId);
        return entry == null ? null : entry.panel().node();
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.PanelOpened opened -> sync(workspace.state());
            case WorkspaceEvent.PanelClosed closed -> sync(workspace.state());
            case WorkspaceEvent.LayoutReplaced replaced -> sync(replaced.state());
            case WorkspaceEvent.PanelDockingChanged changed -> applyState(changed.panel());
            case WorkspaceEvent.PanelMoved moved -> applyState(moved.panel());
            case WorkspaceEvent.PanelConfigured configured -> applyState(configured.panel());
            case WorkspaceEvent.PanelFocused focused -> {
                Entry entry = entries.get(focused.panelId());
                if (entry != null) entry.widget().bringToFront();
            }
            case WorkspaceEvent.InstrumentSelected selected -> route(selected.group(), selected.selection(), selected.sourcePanelId());
            case WorkspaceEvent.ListingSelected selected -> route(selected.group(), selected.selection(), selected.sourcePanelId());
            default -> { }
        }
    }

    private void route(String group, Selection selection, String sourcePanelId) {
        for (Entry entry : entries.values()) {
            if (group.equals(entry.state().group()) && !entry.state().panelId().equals(sourcePanelId)) {
                entry.panel().selectionChanged(selection);
            }
        }
    }

    private void sync(WorkspaceState state) {
        List<String> ids = state.panels().stream().map(PanelState::panelId).toList();
        for (String id : new ArrayList<>(entries.keySet())) {
            if (!ids.contains(id)) dispose(id);
        }
        for (PanelState panel : state.panels()) {
            if (!entries.containsKey(panel.panelId())) create(panel);
            else applyState(panel);
        }
    }

    private void create(PanelState state) {
        WorkspacePanel panel = factory.create(state, workspace);
        DockWidget widget = new DockWidget(panel.title().getValue(), panel.node());
        panel.title().addListener((observable, oldValue, value) -> widget.setTitle(value));
        widget.getActionsBox().getChildren().addAll(panel.headerControls());
        widget.setOnRefresh(panel::refresh);
        widget.setOnClose(() -> workspace.execute(new WorkspaceCommand.ClosePanel(state.panelId())));
        widget.setOnGeometryChanged(geometry -> workspace.execute(new WorkspaceCommand.MovePanel(state.panelId(),
                new PanelBounds(geometry.x(), geometry.y(), geometry.width(), geometry.height()))));
        widget.setOnDockingChanged(undocked -> {
            if (currentState(state.panelId()).undocked() != undocked) {
                workspace.execute(new WorkspaceCommand.UndockPanel(state.panelId(), undocked));
            }
        });
        widget.setOnMaximizedChanged(maximized -> {
            if (currentState(state.panelId()).maximized() != maximized) {
                workspace.execute(new WorkspaceCommand.MaximizePanel(state.panelId(), maximized));
            }
        });
        // The widget owns setOnMousePressed for resizing; observe through a filter instead.
        widget.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> workspace.execute(new WorkspaceCommand.FocusPanel(state.panelId())));
        IconButton link = new IconButton(Icons.LINK, "Verknüpfung");
        link.setOnAction(event -> {
            ContextMenu menu = new ContextMenu();
            menu.getItems().addAll(groupMenu(state.panelId()).getItems());
            menu.show(link, javafx.geometry.Side.BOTTOM, 0, 0);
        });
        widget.getControlsBox().getChildren().add(0, link);
        entries.put(state.panelId(), new Entry(widget, panel, state, link));
        state.boundsIfPlaced().ifPresentOrElse(bounds -> {
            widget.setPrefSize(bounds.width(), bounds.height());
            addWidget(widget);
            widget.setGeometry(new DockWidget.Geometry(bounds.x(), bounds.y(), bounds.width(), bounds.height()));
        }, () -> {
            widget.setPrefSize(defaultWidth(state), defaultHeight(state));
            addWidget(widget);
        });
        rebuildOptions(state.panelId());
        state.groupIfLinked().flatMap(workspace::selection).ifPresent(panel::selectionChanged);
        applyState(state);
    }

    private PanelState currentState(String panelId) {
        return workspace.state().panel(panelId).orElse(entries.get(panelId).state());
    }

    private void applyState(PanelState state) {
        Entry entry = entries.get(state.panelId());
        if (entry == null) return;
        entries.put(state.panelId(), new Entry(entry.widget(), entry.panel(), state, entry.link()));
        entry.panel().apply(state);
        entry.link().setIcon(state.linked() ? Icons.LINK : Icons.LINK_OFF);
        entry.link().setTooltipText(state.linked() ? "Verknüpfung: Gruppe " + state.group() : "Nicht verknüpft");
        DockWidget widget = entry.widget();
        if (state.undocked() != widget.isUndocked()) {
            if (state.undocked()) widget.undockNow();
            else widget.redockNow();
        }
        if (!state.undocked() && state.maximized() != widget.isMaximized()) widget.setMaximized(state.maximized());
        if (!state.maximized() && !state.undocked()) {
            state.boundsIfPlaced().ifPresent(bounds -> {
                DockWidget.Geometry current = widget.geometry();
                if (current == null || Math.abs(current.x() - bounds.x()) > 0.5 || Math.abs(current.y() - bounds.y()) > 0.5
                        || Math.abs(current.width() - bounds.width()) > 0.5 || Math.abs(current.height() - bounds.height()) > 0.5) {
                    widget.setGeometry(new DockWidget.Geometry(bounds.x(), bounds.y(), bounds.width(), bounds.height()));
                }
            });
        }
    }

    private void rebuildOptions(String panelId) {
        Entry entry = entries.get(panelId);
        var menu = entry.widget().getOptionsMenu();
        menu.getItems().clear();
        menu.getItems().addAll(entry.panel().options());
        menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(groupMenu(panelId));
    }

    /** Let the user link the panel to group A, B, C or detach it. */
    private Menu groupMenu(String panelId) {
        Menu groups = new Menu("Verknüpfung");
        ToggleGroup toggle = new ToggleGroup();
        PanelState state = currentState(panelId);
        for (String group : List.of(WorkspaceState.DEFAULT_GROUP, "B", "C")) {
            RadioMenuItem item = new RadioMenuItem("Gruppe " + group);
            item.setToggleGroup(toggle);
            item.setSelected(group.equals(state.group()));
            item.setOnAction(event -> relink(panelId, group));
            groups.getItems().add(item);
        }
        RadioMenuItem none = new RadioMenuItem("Unverknüpft");
        none.setToggleGroup(toggle);
        none.setSelected(!state.linked());
        none.setOnAction(event -> relink(panelId, null));
        groups.getItems().add(none);
        return groups;
    }

    private void relink(String panelId, String group) {
        PanelState state = currentState(panelId);
        workspace.execute(new WorkspaceCommand.ClosePanel(panelId))
                .thenRun(() -> workspace.execute(new WorkspaceCommand.OpenPanel(state.kind(), group, state.settings(), false)));
    }

    private double defaultWidth(PanelState state) {
        return switch (state.kind()) {
            case CHART -> getWidth() > 0 ? Math.max(520, getWidth() * 0.68) : 760;
            case QUOTE -> 360;
            default -> 480;
        };
    }

    private double defaultHeight(PanelState state) {
        return switch (state.kind()) {
            case CHART -> getHeight() > 0 ? Math.max(360, getHeight() * 0.62) : 480;
            case QUOTE -> 220;
            default -> 320;
        };
    }

    private void dispose(String id) {
        Entry entry = entries.remove(id);
        if (entry == null) return;
        entry.widget().closeDetachedWindow();
        removeWidget(entry.widget());
        entry.panel().close();
    }

    public void closeAll() {
        events.close();
        for (String id : new ArrayList<>(entries.keySet())) dispose(id);
    }
}
