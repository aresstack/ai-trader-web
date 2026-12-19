package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.toolwindow.ToolRail;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.window.DockPane;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Central area: the free-floating, snapping, resizable, dockable windows of the original
 * application. It shows every panel of the perspective that is in no tool slot; the panel
 * instances themselves live in the {@link PanelRegistry}. Geometry, docking, focus and
 * placement travel through commands so every client sees the same arrangement.
 */
public final class PanelHost extends DockPane {
    private static final Map<String, String> SLOT_LABELS = Map.of(
            "LEFT_TOP", "Links oben", "LEFT_BOTTOM", "Links unten", "RIGHT_TOP", "Rechts oben", "RIGHT_BOTTOM", "Rechts unten");

    private final FxWorkspace workspace;
    private final PanelRegistry registry;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Subscription events;
    private final ObservableList<MinimizedWindow> minimized = FXCollections.observableArrayList();
    private final ObservableList<MinimizedWindow> minimizedView = FXCollections.unmodifiableObservableList(minimized);
    private DockTargets dockTargets;

    private record Entry(DockWidget widget, WorkspacePanel panel, IconButton link) { }

    /** A window parked in the status bar; the title names the instrument so charts stay apart. */
    public record MinimizedWindow(String panelId, PanelKind kind, String title) { }

    /** Docking targets outside the centre, found by scene coordinates while a title bar is dragged. */
    public interface DockTargets {
        Optional<String> slotAt(double sceneX, double sceneY);

        /** Highlight a slot, or clear with null. */
        void highlight(String slot);
    }

    public PanelHost(FxWorkspace workspace, PanelRegistry registry) {
        this.workspace = workspace;
        this.registry = registry;
        getStyleClass().add("workspace-area");
        events = workspace.onEvent(this::onEvent);
        sync(workspace.state());
        widthProperty().addListener((observable, oldValue, value) -> entries.values().forEach(entry -> entry.widget().fillParent()));
        heightProperty().addListener((observable, oldValue, value) -> entries.values().forEach(entry -> entry.widget().fillParent()));
        acceptRailDrops();
        installSnapOverlay();
    }

    public int openPanelCount() {
        return entries.size();
    }

    public Node panelNode(String panelId) {
        Entry entry = entries.get(panelId);
        return entry == null ? null : entry.panel().node();
    }

    /** The window frame of a central panel, also while it is minimized. */
    public DockWidget widget(String panelId) {
        Entry entry = entries.get(panelId);
        return entry == null ? null : entry.widget();
    }

    /** Minimized windows of this perspective in the order they were opened. */
    public ObservableList<MinimizedWindow> minimizedWindows() {
        return minimizedView;
    }

    public void setDockTargets(DockTargets targets) {
        dockTargets = targets;
    }

    private DockWidget.DragDock dragDock(String panelId) {
        return new DockWidget.DragDock() {
            @Override public boolean hover(double sceneX, double sceneY) {
                if (dockTargets == null) return false;
                Optional<String> slot = dockTargets.slotAt(sceneX, sceneY);
                dockTargets.highlight(slot.orElse(null));
                return slot.isPresent();
            }

            @Override public boolean drop(double sceneX, double sceneY) {
                if (dockTargets == null) return false;
                Optional<String> slot = dockTargets.slotAt(sceneX, sceneY);
                dockTargets.highlight(null);
                slot.ifPresent(target -> workspace.execute(new WorkspaceCommand.MoveTool(panelId, target, Integer.MAX_VALUE)));
                return slot.isPresent();
            }

            @Override public void cancel() {
                if (dockTargets != null) dockTargets.highlight(null);
            }
        };
    }

    private final demo.ui.fx.window.SnapOverlay snapOverlay = new demo.ui.fx.window.SnapOverlay();

    /** The overlay lives in this pane and is sized with it; shown only while a drag asks for zones. */
    private void installSnapOverlay() {
        if (!getChildren().contains(snapOverlay)) getChildren().add(snapOverlay);
        snapOverlay.resizeRelocate(0, 0, getWidth(), getHeight());
        widthProperty().addListener((observable, oldValue, value) -> snapOverlay.resizeRelocate(0, 0, getWidth(), getHeight()));
        heightProperty().addListener((observable, oldValue, value) -> snapOverlay.resizeRelocate(0, 0, getWidth(), getHeight()));
    }

    /** The zone overlay for one widget: show on request, highlight under the pointer, snap on drop. */
    private DockWidget.SnapZones snapZones(String panelId) {
        return new DockWidget.SnapZones() {
            @Override public void show() {
                snapOverlay.resizeRelocate(0, 0, getWidth(), getHeight());
                snapOverlay.show(demo.ui.fx.window.SnapSettings.get().layoutFor(workspace.state().perspectiveId()));
            }

            @Override public boolean hover(double sceneX, double sceneY) {
                javafx.geometry.Point2D local = sceneToLocal(sceneX, sceneY);
                return snapOverlay.highlightAt(local.getX(), local.getY()) >= 0;
            }

            @Override public boolean drop(double sceneX, double sceneY) {
                javafx.geometry.Point2D local = sceneToLocal(sceneX, sceneY);
                int index = snapOverlay.highlightAt(local.getX(), local.getY());
                snapOverlay.hide();
                if (index < 0) return false;
                workspace.execute(new WorkspaceCommand.SnapPanel(panelId, snapOverlay.snapLayout().zones().get(index), getWidth(), getHeight()));
                return true;
            }

            @Override public void hide() {
                snapOverlay.hide();
            }
        };
    }

    /** A tool button dragged from a rail and dropped here floats as a window. */
    private void acceptRailDrops() {
        setOnDragOver(event -> {
            if (ToolRail.dragged(event) != null) {
                event.acceptTransferModes(TransferMode.MOVE);
                if (!getStyleClass().contains("drop-target")) getStyleClass().add("drop-target");
            }
            event.consume();
        });
        setOnDragExited(event -> getStyleClass().remove("drop-target"));
        setOnDragDropped(event -> {
            String panelId = ToolRail.dragged(event);
            if (panelId != null) {
                workspace.execute(new WorkspaceCommand.MoveTool(panelId, ToolArrangement.CENTER, 0));
                event.setDropCompleted(true);
            }
            getStyleClass().remove("drop-target");
            event.consume();
        });
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.PanelOpened opened -> sync(workspace.state());
            case WorkspaceEvent.PanelClosed closed -> sync(workspace.state());
            case WorkspaceEvent.ToolsChanged changed -> sync(workspace.state());
            case WorkspaceEvent.LayoutReplaced replaced -> sync(replaced.state());
            case WorkspaceEvent.PanelDockingChanged changed -> applyState(changed.panel());
            case WorkspaceEvent.PanelMoved moved -> applyState(moved.panel());
            case WorkspaceEvent.PanelMinimized changed -> applyState(changed.panel());
            case WorkspaceEvent.PanelConfigured configured -> applyState(configured.panel());
            case WorkspaceEvent.PanelFocused focused -> {
                Entry entry = entries.get(focused.panelId());
                if (entry != null) entry.widget().bringToFront();
            }
            default -> { }
        }
    }

    /** Show exactly the panels that float in the centre; others are only taken out of their frame. */
    private void sync(WorkspaceState state) {
        List<String> central = state.panels().stream().map(PanelState::panelId).filter(state::inCenter).toList();
        for (String id : new ArrayList<>(entries.keySet())) {
            if (!central.contains(id)) dispose(id);
        }
        for (PanelState panel : state.panels()) {
            if (!state.inCenter(panel.panelId())) continue;
            if (!entries.containsKey(panel.panelId())) create(panel);
            else applyState(panel);
        }
        refreshMinimized();
    }

    private void create(PanelState state) {
        WorkspacePanel panel = registry.panel(state);
        PanelRegistry.detach(panel.node());
        DockWidget widget = new DockWidget(panel.title().getValue(), panel.node());
        panel.title().addListener((observable, oldValue, value) -> {
            widget.setTitle(value);
            refreshMinimized();
        });
        widget.getActionsBox().getChildren().addAll(panel.headerControls());
        widget.setOnRefresh(panel::refresh);
        widget.setOnClose(() -> workspace.execute(new WorkspaceCommand.ClosePanel(state.panelId())));
        widget.setOnGeometryChanged(geometry -> workspace.execute(new WorkspaceCommand.MovePanel(state.panelId(),
                new PanelBounds(geometry.x(), geometry.y(), geometry.width(), geometry.height()))));
        widget.setOnDockingChanged(undocked -> {
            if (registry.state(state.panelId()).undocked() != undocked) {
                workspace.execute(new WorkspaceCommand.UndockPanel(state.panelId(), undocked));
            }
        });
        widget.setOnMinimize(() -> workspace.execute(new WorkspaceCommand.MinimizePanel(state.panelId(), true)));
        widget.setDragDock(dragDock(state.panelId()));
        widget.setSnapZones(snapZones(state.panelId()));
        widget.setOnMaximizedChanged(maximized -> {
            if (registry.state(state.panelId()).maximized() != maximized) {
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
        entries.put(state.panelId(), new Entry(widget, panel, link));
        state.boundsIfPlaced().ifPresentOrElse(bounds -> {
            widget.setPrefSize(bounds.width(), bounds.height());
            addWidget(widget);
            widget.setGeometry(new DockWidget.Geometry(bounds.x(), bounds.y(), bounds.width(), bounds.height()));
        }, () -> {
            widget.setPrefSize(defaultWidth(state), defaultHeight(state));
            addWidget(widget);
        });
        rebuildOptions(state.panelId());
        applyState(state);
    }

    private void applyState(PanelState state) {
        Entry entry = entries.get(state.panelId());
        if (entry == null) return;
        DockWidget widget = entry.widget();
        entry.link().setIcon(state.linked() ? Icons.LINK : Icons.LINK_OFF);
        entry.link().setTooltipText(state.linked() ? "Verknüpft mit Gruppe " + state.group()
                : "Eigenes Instrument – nicht verknüpft");
        if (state.minimized()) {
            // Parked: the frame leaves the pane, the panel instance and its frame stay alive.
            if (widget.isUndocked()) widget.redockNow();
            if (getChildren().contains(widget)) removeWidget(widget);
            refreshMinimized();
            return;
        }
        // Only a frame coming back from the status bar re-enters the pane; an undocked one lives in its own stage.
        if (!widget.isUndocked() && !getChildren().contains(widget)) {
            getChildren().add(widget);
            widget.bringToFront();
            widget.fillParent();
        }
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
        refreshMinimized();
    }

    private void refreshMinimized() {
        List<MinimizedWindow> parked = new ArrayList<>();
        entries.forEach((id, entry) -> {
            PanelState state = registry.state(id);
            if (state != null && state.minimized()) {
                parked.add(new MinimizedWindow(id, state.kind(), entry.panel().title().getValue()));
            }
        });
        if (!parked.equals(minimized)) minimized.setAll(parked);
    }

    private void rebuildOptions(String panelId) {
        Entry entry = entries.get(panelId);
        var menu = entry.widget().getOptionsMenu();
        menu.getItems().clear();
        menu.getItems().addAll(entry.panel().options());
        menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(groupMenu(panelId));
        menu.getItems().add(dockMenu(panelId));
    }

    /**
     * Let the user link the panel explicitly to group A, B or C, or keep its own instrument.
     * Linking is never presupposed: a new window starts with its own instrument.
     */
    private Menu groupMenu(String panelId) {
        Menu groups = new Menu("Verknüpfung");
        ToggleGroup toggle = new ToggleGroup();
        PanelState state = registry.state(panelId);
        for (String group : List.of(WorkspaceState.DEFAULT_GROUP, "B", "C")) {
            RadioMenuItem item = new RadioMenuItem("Gruppe " + group);
            item.setToggleGroup(toggle);
            item.setSelected(group.equals(state.group()));
            item.setOnAction(event -> workspace.execute(new WorkspaceCommand.LinkPanel(panelId, group)));
            groups.getItems().add(item);
        }
        RadioMenuItem none = new RadioMenuItem("Eigenes Instrument (unverknüpft)");
        none.setToggleGroup(toggle);
        none.setSelected(!state.linked());
        none.setOnAction(event -> workspace.execute(new WorkspaceCommand.LinkPanel(panelId, null)));
        groups.getItems().add(none);
        return groups;
    }

    /** Move the same panel into one of the four tool slots. */
    private Menu dockMenu(String panelId) {
        Menu dock = new Menu("Anheften");
        for (String slot : ToolArrangement.SLOTS) {
            MenuItem item = new MenuItem(SLOT_LABELS.get(slot));
            item.setOnAction(event -> workspace.execute(new WorkspaceCommand.MoveTool(panelId, slot, Integer.MAX_VALUE)));
            dock.getItems().add(item);
        }
        return dock;
    }

    private double defaultWidth(PanelState state) {
        return switch (state.kind()) {
            case CHART, TIMEFRAMES -> getWidth() > 0 ? Math.max(520, getWidth() * 0.68) : 760;
            case QUOTE -> 360;
            case EXCHANGES -> getWidth() > 0 ? Math.min(820, getWidth() * 0.9) : 820;
            case TIME_AND_SALES -> 420;
            case DEPTH -> 620;
            default -> 480;
        };
    }

    private double defaultHeight(PanelState state) {
        return switch (state.kind()) {
            case CHART -> getHeight() > 0 ? Math.max(360, getHeight() * 0.62) : 480;
            case TIMEFRAMES -> getHeight() > 0 ? Math.max(260, getHeight() * 0.42) : 320;
            case QUOTE -> 220;
            case EXCHANGES -> 260;
            case TIME_AND_SALES -> 420;
            case DEPTH -> 340;
            default -> 320;
        };
    }

    /** Remove the window; the panel instance stays in the registry until it is closed. */
    private void dispose(String id) {
        Entry entry = entries.remove(id);
        if (entry == null) return;
        entry.widget().closeDetachedWindow();
        removeWidget(entry.widget());
        PanelRegistry.detach(entry.panel().node());
        refreshMinimized();
    }

    public void closeAll() {
        events.close();
        for (String id : new ArrayList<>(entries.keySet())) dispose(id);
    }
}
