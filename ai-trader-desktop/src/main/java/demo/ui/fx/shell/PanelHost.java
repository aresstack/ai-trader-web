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
import javafx.collections.ListChangeListener;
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
 *
 * <p>Where a new window goes is decided by the workspace ({@code WindowPlaces}); this pane only says
 * how much room there is. Every window keeps its share of the area: when the main window or a side
 * column changes size, all windows move along.
 */
public final class PanelHost extends DockPane {
    private static final Map<String, String> SLOT_LABELS = Map.of(
            "LEFT_TOP", "Links oben", "LEFT_BOTTOM", "Links unten", "RIGHT_TOP", "Rechts oben", "RIGHT_BOTTOM", "Rechts unten");

    private final FxWorkspace workspace;
    private final PanelRegistry registry;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    /** Windows whose docking or maximising the user just changed and the workspace has not answered yet. */
    private final java.util.Set<String> pendingDocking = new java.util.HashSet<>();
    private final java.util.Set<String> pendingMaximize = new java.util.HashSet<>();
    /** True while the workspace's state is written into a window, so that this is not taken for a user action. */
    private boolean applying;
    private final Subscription events;
    private final ObservableList<MinimizedWindow> minimized = FXCollections.observableArrayList();
    private final ObservableList<MinimizedWindow> minimizedView = FXCollections.unmodifiableObservableList(minimized);
    private final ObservableList<TaskbarWindow> taskbar = FXCollections.observableArrayList();
    private final ObservableList<TaskbarWindow> taskbarView = FXCollections.unmodifiableObservableList(taskbar);
    private DockTargets dockTargets;
    /** True while windows follow the size of the area, so that the task bar is worked out once at the end. */
    private boolean placing;
    /** The area the workspace was told last; empty until this pane was on screen. */
    private String reportedArea = "";
    private final javafx.animation.PauseTransition areaSettled = new javafx.animation.PauseTransition(javafx.util.Duration.millis(300));
    private final Subscription snapSettings;

    private record Entry(DockWidget widget, WorkspacePanel panel, IconButton link) { }

    /** A window parked in the status bar; the title names the instrument so charts stay apart. */
    public record MinimizedWindow(String panelId, PanelKind kind, String title) { }

    /** A free-floating window of this perspective as the task bar shows it: identity, title and state. */
    public record TaskbarWindow(String panelId, PanelKind kind, String title, WindowState state) { }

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
        // The stacking order of the frames is the z-order; it decides which window is active or covered.
        getChildren().addListener((ListChangeListener<Node>) change -> refreshTaskbar());
        sync(workspace.state());
        acceptRailDrops();
        installSnapOverlay();
        areaSettled.setOnFinished(event -> reportArea(true));
        snapSettings = demo.ui.fx.window.SnapSettings.get().onChange(changed -> javafx.application.Platform.runLater(() -> {
            requestLayout();
            reportArea(true);
        }));
    }

    // ── Places ─────────────────────────────────────────────────

    private static int gap() {
        return demo.ui.fx.window.SnapSettings.get().gap();
    }

    /** The area has a size, or another one: every window goes to its share of it. */
    @Override protected void layoutChildren() {
        super.layoutChildren();
        if (getWidth() <= 0 || getHeight() <= 0) return;
        placing = true;
        try {
            entries.forEach(this::place);
        } finally {
            placing = false;
        }
        refreshTaskbar();
        // At first sight at once, because windows wait for their place; then whenever the size came to rest.
        boolean first = reportedArea.isEmpty();
        if (first) reportArea(false);
        if (first || !area().equals(reportedArea)) areaSettled.playFromStart();
    }

    private String area() {
        return Math.round(getWidth()) + "x" + Math.round(getHeight()) + "/" + gap();
    }

    /** Tell the workspace how much room there is; it answers with places for the windows that have none. */
    private void reportArea(boolean settled) {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        reportedArea = area();
        workspace.execute(new WorkspaceCommand.PlaceWindows(workspace.state().perspectiveId(), getWidth(), getHeight(), gap(), settled));
    }

    /** Puts a docked window where the workspace wants it, in an area of the present size. */
    private void place(String panelId, Entry entry) {
        DockWidget widget = entry.widget();
        PanelState state = registry.state(panelId);
        if (state == null || widget.getParent() != this) return;
        // A window that waits for its place is not shown at a wrong one.
        widget.setVisible(state.bounds() != null || widget.isMaximized());
        if (widget.isMaximized()) {
            widget.fillParent();
            return;
        }
        // Not while the user holds the window: a report in the middle of a drag would tear it from the pointer.
        if (state.bounds() == null || getWidth() <= 0 || getHeight() <= 0 || widget.isPressed()) return;
        PanelBounds bounds = state.bounds().in(getWidth(), getHeight(), gap());
        double width = Math.max(bounds.width(), Math.min(DockWidget.MIN_WIDTH, getWidth()));
        double height = Math.max(bounds.height(), Math.min(DockWidget.MIN_HEIGHT, getHeight()));
        // Only a window that had to stay larger than its share could stick out; it moves in by that much.
        double x = width > bounds.width() ? Math.min(bounds.x(), getWidth() - width) : bounds.x();
        double y = height > bounds.height() ? Math.min(bounds.y(), getHeight() - height) : bounds.y();
        DockWidget.Geometry current = widget.geometry();
        if (Math.abs(current.x() - x) > 0.5 || Math.abs(current.y() - y) > 0.5
                || Math.abs(current.width() - width) > 0.5 || Math.abs(current.height() - height) > 0.5) {
            widget.setGeometry(new DockWidget.Geometry(x, y, width, height));
        }
    }

    /** The user let go of a window: its place is now their own, unless it was only a click on the title bar. */
    private void userPlaced(String panelId, DockWidget.Geometry geometry) {
        PanelBounds now = new PanelBounds(geometry.x(), geometry.y(), geometry.width(), geometry.height(), getWidth(), getHeight());
        PanelState state = registry.state(panelId);
        if (state != null && state.bounds() != null && state.bounds().in(getWidth(), getHeight(), gap()).near(now)) {
            javafx.application.Platform.runLater(this::requestLayout);
            return;
        }
        workspace.execute(new WorkspaceCommand.MovePanel(panelId, now));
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

    /**
     * Every free-floating window of this perspective with its current state, in the stable order
     * the windows were opened; the task bar in the status bar shows exactly this list.
     */
    public ObservableList<TaskbarWindow> taskbarWindows() {
        return taskbarView;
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
                demo.ui.fx.window.SnapSettings settings = demo.ui.fx.window.SnapSettings.get();
                snapOverlay.show(settings.layoutFor(workspace.state().perspectiveId()), settings.gap());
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
                workspace.execute(new WorkspaceCommand.SnapPanel(panelId, snapOverlay.snapLayout().zones().get(index), getWidth(), getHeight(),
                        demo.ui.fx.window.SnapSettings.get().gap()));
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
        refreshTaskbar();
        // Opened before the workspace knew this area; it asks for its place now.
        if (!reportedArea.isEmpty() && state.panels().stream().anyMatch(panel -> panel.bounds() == null
                && !panel.minimized() && !panel.undocked() && state.inCenter(panel.panelId()))) reportArea(false);
    }

    private void create(PanelState state) {
        WorkspacePanel panel = registry.panel(state);
        PanelRegistry.detach(panel.node());
        DockWidget widget = new DockWidget(panel.title().getValue(), panel.node());
        panel.title().addListener((observable, oldValue, value) -> {
            widget.setTitle(value);
            refreshTaskbar();
        });
        if (panel.headerCentre() != null) widget.setHeaderCentre(panel.headerCentre(), panel.titleControls(), panel.headerControls());
        else widget.getActionsBox().getChildren().addAll(panel.headerControls());
        widget.setOnRefresh(panel::refresh);
        widget.setOnClose(() -> workspace.execute(new WorkspaceCommand.ClosePanel(state.panelId())));
        widget.setOnGeometryChanged(geometry -> userPlaced(state.panelId(), geometry));
        widget.setOnDockingChanged(undocked -> {
            // Only what the user did becomes a command; what applyState() just set is the workspace's own word.
            if (applying || registry.state(state.panelId()).undocked() == undocked) return;
            userChange(pendingDocking, state.panelId(), new WorkspaceCommand.UndockPanel(state.panelId(), undocked));
        });
        widget.setOnMinimize(() -> workspace.execute(new WorkspaceCommand.MinimizePanel(state.panelId(), true)));
        widget.setDragDock(dragDock(state.panelId()));
        widget.setSnapZones(snapZones(state.panelId()));
        // Geometry and stage focus feed the window states of the task bar.
        javafx.beans.InvalidationListener moved = observable -> {
            if (!placing) refreshTaskbar();
        };
        widget.layoutXProperty().addListener(moved);
        widget.layoutYProperty().addListener(moved);
        widget.widthProperty().addListener(moved);
        widget.heightProperty().addListener(moved);
        widget.setOnWindowFocusChanged(this::refreshTaskbar);
        widget.setOnMaximizedChanged(maximized -> {
            // Back from filling the area: to its place in the area as it is now, not as it was before.
            if (!maximized) requestLayout();
            if (applying || registry.state(state.panelId()).maximized() == maximized) return;
            userChange(pendingMaximize, state.panelId(), new WorkspaceCommand.MaximizePanel(state.panelId(), maximized));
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
        widget.setVisible(false);
        addWidget(widget);
        rebuildOptions(state.panelId());
        widget.setOnOptions(() -> rebuildOptions(state.panelId()));
        applyState(state);
    }

    /**
     * Send what the user did to a window and remember that it is on its way. Until the workspace
     * has answered, reports about that window do not touch this property: they may describe the
     * time before the click, and applying them would undo it and send the opposite command, which
     * the next report undoes again, without end.
     */
    private void userChange(java.util.Set<String> pending, String panelId, WorkspaceCommand command) {
        pending.add(panelId);
        workspace.execute(command).whenComplete((result, failure) -> javafx.application.Platform.runLater(() -> pending.remove(panelId)));
    }

    private void applyState(PanelState reported) {
        Entry entry = entries.get(reported.panelId());
        if (entry == null) return;
        // The report may be older than the workspace is by now; the latest state is what counts.
        PanelState latest = registry.state(reported.panelId());
        PanelState state = latest == null ? reported : latest;
        applying = true;
        try {
            apply(entry, state);
        } finally {
            applying = false;
        }
        refreshTaskbar();
    }

    private void apply(Entry entry, PanelState state) {
        DockWidget widget = entry.widget();
        entry.link().setIcon(state.linked() ? Icons.LINK : Icons.LINK_OFF);
        entry.link().setTooltipText(state.linked() ? "Verknüpft mit Gruppe " + state.group()
                : "Eigenes Instrument – nicht verknüpft");
        if (state.minimized()) {
            // Parked: the frame leaves the pane, the panel instance and its frame stay alive.
            if (widget.isUndocked()) widget.redockNow();
            if (getChildren().contains(widget)) removeWidget(widget);
            return;
        }
        // Only a frame coming back from the status bar re-enters the pane; an undocked one lives in its own stage.
        if (!widget.isUndocked() && !getChildren().contains(widget)) {
            getChildren().add(widget);
            widget.bringToFront();
            widget.fillParent();
        }
        if (state.undocked() != widget.isUndocked() && !pendingDocking.contains(state.panelId())) {
            if (state.undocked()) widget.undockNow();
            else widget.redockNow();
        }
        if (!state.undocked() && !widget.isUndocked() && state.maximized() != widget.isMaximized()
                && !pendingMaximize.contains(state.panelId())) {
            widget.setMaximized(state.maximized());
        }
        place(state.panelId(), entry);
    }

    private void refreshTaskbar() {
        List<DockWidget> stacked = getChildren().stream().filter(DockWidget.class::isInstance).map(DockWidget.class::cast).toList();
        DockWidget top = stacked.isEmpty() ? null : stacked.get(stacked.size() - 1);
        boolean stageFocused = entries.values().stream().anyMatch(entry -> entry.widget().isWindowFocused());
        List<TaskbarWindow> windows = new ArrayList<>();
        List<MinimizedWindow> parked = new ArrayList<>();
        entries.forEach((id, entry) -> {
            PanelState state = registry.state(id);
            if (state == null) return;
            String title = entry.panel().title().getValue();
            WindowState windowState = windowState(entry.widget(), state, stacked, top, stageFocused);
            windows.add(new TaskbarWindow(id, state.kind(), title, windowState));
            if (windowState == WindowState.MINIMIZED) parked.add(new MinimizedWindow(id, state.kind(), title));
        });
        if (!windows.equals(taskbar)) taskbar.setAll(windows);
        if (!parked.equals(minimized)) minimized.setAll(parked);
    }

    /** Minimized beats everything; an undocked stage knows its own focus; docked frames follow the stacking order. */
    private static WindowState windowState(DockWidget widget, PanelState state, List<DockWidget> stacked, DockWidget top, boolean stageFocused) {
        if (state.minimized()) return WindowState.MINIMIZED;
        if (widget.isUndocked()) return widget.isWindowFocused() ? WindowState.FOCUSED : WindowState.VISIBLE;
        int index = stacked.indexOf(widget);
        if (index < 0) return WindowState.VISIBLE;
        if (widget == top && !stageFocused) return WindowState.FOCUSED;
        List<WindowOcclusion.Rect> above = stacked.subList(index + 1, stacked.size()).stream().map(PanelHost::rect).toList();
        return WindowOcclusion.isCovered(rect(widget), above) ? WindowState.COVERED : WindowState.VISIBLE;
    }

    private static WindowOcclusion.Rect rect(DockWidget widget) {
        return new WindowOcclusion.Rect(widget.getLayoutX(), widget.getLayoutY(), widget.getWidth(), widget.getHeight());
    }

    private void rebuildOptions(String panelId) {
        Entry entry = entries.get(panelId);
        var menu = entry.widget().getOptionsMenu();
        menu.getItems().clear();
        menu.getItems().addAll(entry.panel().options());
        menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(groupMenu(panelId));
        menu.getItems().add(dockMenu(panelId));
        demo.ui.fx.research.school.SchoolHelp.addTo(menu.getItems(), registry.state(panelId).kind());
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

    /** Remove the window; the panel instance stays in the registry until it is closed. */
    private void dispose(String id) {
        Entry entry = entries.remove(id);
        if (entry == null) return;
        entry.widget().closeDetachedWindow();
        removeWidget(entry.widget());
        PanelRegistry.detach(entry.panel().node());
        refreshTaskbar();
    }

    public void closeAll() {
        events.close();
        snapSettings.close();
        areaSettled.stop();
        for (String id : new ArrayList<>(entries.keySet())) dispose(id);
    }
}
