package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WindowPlace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.toolwindow.ToolRail;
import demo.ui.fx.window.DockPane;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.window.ScreenPlaces;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Region;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Central area: the free-floating, snapping, resizable, dockable windows of the original
 * application. It shows every panel of the perspective that is in no tool slot; the panel
 * instances themselves live in the {@link PanelRegistry}. Geometry, docking, focus and
 * placement travel through commands so every client sees the same arrangement.
 *
 * <p>Where a new window goes is decided by the workspace ({@code WindowPlaces}); this pane only says
 * how much room there is. Every window keeps its share of the area: when the main window or a side
 * column changes size, all windows move along.
 *
 * <p>When a perspective is shown for the first time, its windows are built one after another ({@link WindowQueue}); until
 * then their places are marked. A window the user opens is built at once.
 */
public final class PanelHost extends DockPane {
    private static final Map<String, String> SLOT_LABELS = Map.of(
            "LEFT_TOP", "Links oben", "LEFT_BOTTOM", "Links unten", "RIGHT_TOP", "Rechts oben", "RIGHT_BOTTOM", "Rechts unten");

    private final FxWorkspace workspace;
    private final PanelRegistry registry;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    /** The places of windows that are still to be built. */
    private final Map<String, ComingWindow> coming = new LinkedHashMap<>();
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
    private Function<String, DockWidget.DragDock> carried = panelId -> null;
    /** Null where windows have no tabs to move, in tests. */
    private TabMenu tabs;
    /** True while windows follow the size of the area, so that the task bar is worked out once at the end. */
    private boolean placing;
    /** The area the workspace was told last; empty until this pane was on screen. */
    private String reportedArea = "";
    private final javafx.animation.PauseTransition areaSettled = new javafx.animation.PauseTransition(javafx.util.Duration.millis(300));
    private final Subscription snapSettings;

    private record Entry(DockWidget widget, WorkspacePanel panel) { }

    /** A window parked in the status bar; the title names the instrument so charts stay apart. */
    public record MinimizedWindow(String panelId, PanelKind kind, String title) { }

    /** A free-floating window of this perspective as the task bar shows it: what it is called, its whole title and its state. */
    public record TaskbarWindow(String panelId, String name, String icon, String title, WindowState state) { }

    public PanelHost(FxWorkspace workspace, PanelRegistry registry) {
        this.workspace = workspace;
        this.registry = registry;
        getStyleClass().add("workspace-area");
        events = workspace.onEvent(this::onEvent);
        // The stacking order of the frames is the z-order; it decides which window is active or covered.
        getChildren().addListener((ListChangeListener<Node>) change -> refreshTaskbar());
        sync(workspace.state(), false);
        registry.queue().follow(this);
        acceptRailDrops();
        installSnapOverlay();
        preview.getStyleClass().add("drop-place");
        preview.setManaged(false);
        preview.setMouseTransparent(true);
        preview.setVisible(false);
        getChildren().add(preview);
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
            coming.forEach(this::mark);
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
        DockWidget.Geometry wanted = share(state.bounds());
        DockWidget.Geometry current = widget.geometry();
        if (Math.abs(current.x() - wanted.x()) > 0.5 || Math.abs(current.y() - wanted.y()) > 0.5
                || Math.abs(current.width() - wanted.width()) > 0.5 || Math.abs(current.height() - wanted.height()) > 0.5) {
            widget.setGeometry(wanted);
        }
    }

    /** The share of a window in the area as large as it is now. */
    private DockWidget.Geometry share(PanelBounds share) {
        PanelBounds bounds = share.in(getWidth(), getHeight(), gap());
        double width = Math.max(bounds.width(), Math.min(DockWidget.MIN_WIDTH, getWidth()));
        double height = Math.max(bounds.height(), Math.min(DockWidget.MIN_HEIGHT, getHeight()));
        // Only a window that had to stay larger than its share could stick out; it moves in by that much.
        double x = width > bounds.width() ? Math.min(bounds.x(), getWidth() - width) : bounds.x();
        double y = height > bounds.height() ? Math.min(bounds.y(), getHeight() - height) : bounds.y();
        return new DockWidget.Geometry(x, y, width, height);
    }

    /** Marks where a window will stand that is still to be built. */
    private void mark(String panelId, ComingWindow place) {
        PanelState state = registry.state(panelId);
        boolean seen = state != null && !state.minimized() && !state.undocked() && (state.maximized() || state.bounds() != null)
                && getWidth() > 0 && getHeight() > 0;
        place.setVisible(seen);
        if (!seen) return;
        DockWidget.Geometry geometry = state.maximized() ? new DockWidget.Geometry(0, 0, getWidth(), getHeight()) : share(state.bounds());
        place.resizeRelocate(geometry.x(), geometry.y(), geometry.width(), geometry.height());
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
        return entries.size() + coming.size();
    }

    public Node panelNode(String panelId) {
        Entry entry = entry(panelId);
        return entry == null ? null : entry.panel().node();
    }

    /** The window frame of a central panel, also while it is minimized. */
    public DockWidget widget(String panelId) {
        Entry entry = entry(panelId);
        return entry == null ? null : entry.widget();
    }

    /** The window for whoever needs it now; one whose turn has not come is built for that. */
    private Entry entry(String panelId) {
        if (coming.containsKey(panelId)) registry.queue().now(panelId);
        return entries.get(panelId);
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

    // ── What the user moves about ───────────────────────────────

    /** @param carried where a window can be let go besides the middle while the user moves it by its title bar; by its id */
    void setCarried(Function<String, DockWidget.DragDock> carried) {
        this.carried = carried;
    }

    /** @param tabs what can be done with the tabs of a window in its menu, and with keys in one beside the main window */
    void setTabs(TabMenu tabs) {
        this.tabs = tabs;
    }

    /** The window that lies in front at this point of the screen, also one that is still to be built; null for none. */
    String windowAt(double screenX, double screenY, String except) {
        Point2D at = getScene() == null ? null : screenToLocal(screenX, screenY);
        // What hangs out of the area is cut off.
        if (at == null || !getLayoutBounds().contains(at)) return null;
        for (Node window : windows().reversed()) {
            if (!window.isVisible() || !window.contains(window.parentToLocal(at))) continue;
            String id = Stream.concat(entries.keySet().stream(), coming.keySet().stream()).filter(each -> frame(each) == window).findFirst().orElse(except);
            if (id != null && !id.equals(except)) return id;
        }
        return null;
    }

    /** What stands in the middle for a window, or in a window of its own; one that is still to be built is not built for that. Null for one at the side. */
    Region frame(String panelId) {
        Entry entry = entries.get(panelId);
        return entry == null ? coming.get(panelId) : entry.widget();
    }

    /**
     * Where a window goes that is made of a part of this one and that nobody chose a place for: wherever there is room, and
     * beside one that stands outside the program.
     */
    WindowPlace apart(String panelId) {
        return frame(panelId) instanceof DockWidget widget && widget.isUndocked()
                ? new WindowPlace.Outside(ScreenPlaces.beside(widget.outside())) : new WindowPlace.Free();
    }

    /** Shows where a window would stand; null for no place any more. */
    void preview(PanelBounds place) {
        preview.setVisible(place != null);
        if (place == null) return;
        DockWidget.Geometry geometry = share(place);
        preview.resizeRelocate(geometry.x(), geometry.y(), geometry.width(), geometry.height());
        preview.toFront();
    }

    private final Region preview = new Region();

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
            case WorkspaceEvent.PanelOpened opened -> sync(workspace.state(), true);
            case WorkspaceEvent.PanelClosed closed -> sync(workspace.state(), true);
            case WorkspaceEvent.ToolsChanged changed -> sync(workspace.state(), true);
            case WorkspaceEvent.LayoutReplaced replaced -> sync(replaced.state(), false);
            case WorkspaceEvent.PanelDockingChanged changed -> applyState(changed.panel());
            case WorkspaceEvent.PanelMoved moved -> applyState(moved.panel());
            case WorkspaceEvent.PanelMinimized changed -> applyState(changed.panel());
            case WorkspaceEvent.PanelConfigured configured -> applyState(configured.panel());
            case WorkspaceEvent.PanelFocused focused -> {
                Entry entry = entry(focused.panelId());
                // A window of its own that the user already works in is in front; asking again could take the focus
                // back from the one they have turned to in the meantime.
                if (entry != null && !entry.widget().isWindowFocused()) entry.widget().bringToFront();
            }
            default -> { }
        }
    }

    /**
     * Show exactly the panels that float in the centre; others are only taken out of their frame.
     *
     * @param atOnce whether windows that are missing are built now, or one after another
     */
    private void sync(WorkspaceState state, boolean atOnce) {
        List<String> central = state.panels().stream().map(PanelState::panelId).filter(state::inCenter).toList();
        for (String id : new ArrayList<>(entries.keySet())) {
            if (!central.contains(id)) dispose(id);
        }
        for (String id : new ArrayList<>(coming.keySet())) {
            if (!central.contains(id)) forget(id);
        }
        List<PanelState> missing = new ArrayList<>();
        for (PanelState panel : state.panels()) {
            if (!state.inCenter(panel.panelId())) continue;
            if (entries.containsKey(panel.panelId())) applyState(panel);
            else if (coming.containsKey(panel.panelId())) mark(panel.panelId(), coming.get(panel.panelId()));
            else if (atOnce) create(panel);
            else missing.add(panel);
        }
        announce(missing, state);
        stack(state);
        refreshTaskbar();
        // Opened before the workspace knew this area; it asks for its place now.
        if (!reportedArea.isEmpty() && state.panels().stream().anyMatch(panel -> panel.bounds() == null
                && !panel.minimized() && !panel.undocked() && state.inCenter(panel.panelId()))) reportArea(false);
    }

    /** Marks the places of these windows and lets them wait for their turn: the large ones the user sees come first. */
    private void announce(List<PanelState> missing, WorkspaceState state) {
        List<PanelState> frontToBack = state.fromBackToFront().reversed();
        java.util.Set<String> covered = new java.util.HashSet<>();
        List<WindowOcclusion.Rect> above = new ArrayList<>();
        for (PanelState panel : frontToBack) {
            if (panel.minimized() || panel.undocked() || !state.inCenter(panel.panelId())) continue;
            WindowOcclusion.Rect rect = rect(panel);
            if (WindowOcclusion.isCovered(rect, above)) covered.add(panel.panelId());
            above.add(rect);
        }
        java.util.Comparator<PanelState> large = java.util.Comparator.comparingDouble(panel -> -rect(panel).width() * rect(panel).height());
        missing.stream().sorted(large).forEach(panel -> {
            String id = panel.panelId();
            ComingWindow place = new ComingWindow(panel.label());
            place.setOnMousePressed(event -> registry.queue().now(id));
            coming.put(id, place);
            getChildren().add(place);
            mark(id, place);
            registry.queue().add(id, panel.minimized() || covered.contains(id) ? WindowQueue.Turn.HIDDEN : WindowQueue.Turn.MIDDLE, () -> {
                // Closed a moment ago, the news of it is still on its way.
                PanelState now = registry.state(id);
                if (now == null) forget(id);
                else create(now);
            });
        });
    }

    /** Where a window lies, in an area of any size; good enough to compare windows with each other. */
    private static WindowOcclusion.Rect rect(PanelState panel) {
        double side = 1000;
        if (panel.maximized() || panel.bounds() == null) return new WindowOcclusion.Rect(0, 0, side, side);
        PanelBounds bounds = panel.bounds().in(side, side, 0);
        return new WindowOcclusion.Rect(bounds.x(), bounds.y(), bounds.width(), bounds.height());
    }

    /** A window that was still to be built is not wanted any more. */
    private void forget(String id) {
        registry.queue().drop(id);
        ComingWindow place = coming.remove(id);
        if (place != null) getChildren().remove(place);
    }

    /** The windows lie over each other as the workspace has them, also after a start, which builds them one by one. */
    private void stack(WorkspaceState state) {
        List<Node> wanted = state.fromBackToFront().stream().<Node>map(panel -> {
            Entry entry = entries.get(panel.panelId());
            return entry == null ? coming.get(panel.panelId()) : entry.widget();
        }).filter(Objects::nonNull).filter(getChildren()::contains).toList();
        if (!wanted.equals(windows())) wanted.forEach(Node::toFront);
    }

    /** What stands in this pane from back to front: windows and the places of coming ones. */
    private List<Node> windows() {
        return getChildren().stream().filter(node -> node instanceof DockWidget || node instanceof ComingWindow).toList();
    }

    /** As narrow as the row of tools above a chart gets. */
    private static final double CHART_WIDTH = 240;

    private void create(PanelState state) {
        ComingWindow place = coming.remove(state.panelId());
        WorkspacePanel panel;
        try {
            panel = registry.panel(state);
        } catch (RuntimeException | Error failure) {
            if (place != null) getChildren().remove(place);
            throw failure;
        }
        PanelRegistry.detach(panel.node());
        DockWidget widget = new DockWidget(panel.title().getValue(), panel.node());
        panel.title().addListener((observable, oldValue, value) -> {
            widget.setTitle(value);
            refreshTaskbar();
        });
        if (panel.titleLead() != null) widget.setTitleLead(panel.titleLead(), panel.titleName());
        widget.setTitleCard(panel::titleCard);
        widget.setHeaderContent(panel.headerCentre(), panel.titleControls(), panel.headerControls());
        if (state.kind() == PanelKind.CHART) widget.setLeastContentWidth(CHART_WIDTH);
        widget.setOnRefresh(panel::refresh);
        widget.setOnClose(() -> workspace.execute(new WorkspaceCommand.ClosePanel(state.panelId())));
        widget.setOnGeometryChanged(geometry -> userPlaced(state.panelId(), geometry));
        widget.setOnDockingChanged(undocked -> {
            // Only what the user did becomes a command; what applyState() just set is the workspace's own word.
            if (applying || registry.state(state.panelId()).undocked() == undocked) return;
            userChange(pendingDocking, state.panelId(), new WorkspaceCommand.UndockPanel(state.panelId(), undocked));
        });
        widget.setOutside(() -> {
            PanelState now = registry.state(state.panelId());
            return now == null ? null : now.outside();
        }, stands -> {
            PanelState now = applying ? null : registry.state(state.panelId());
            if (now != null && !stands.equals(now.outside())) workspace.execute(new WorkspaceCommand.PlaceOutside(state.panelId(), stands));
        });
        widget.setOnMinimize(() -> workspace.execute(new WorkspaceCommand.MinimizePanel(state.panelId(), true)));
        widget.setDragDock(carried.apply(state.panelId()));
        widget.setSnapZones(snapZones(state.panelId()));
        widget.setOnKey(event -> {
            if (tabs != null) tabs.pressed(state.panelId(), event);
        });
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
        widget.setOnWorkedIn(() -> workspace.execute(new WorkspaceCommand.FocusPanel(state.panelId())));
        entries.put(state.panelId(), new Entry(widget, panel));
        widget.setOptions(() -> options(state.panelId()));
        widget.setVisible(false);
        int at = place == null ? -1 : getChildren().indexOf(place);
        if (at < 0) addWidget(widget);
        else getChildren().set(at, widget);
        Window worked = place == null ? null : Window.getWindows().stream().filter(Window::isFocused).findFirst().orElse(null);
        applyState(state);
        if (place == null) return;
        // A maximized window goes to the front by itself, also over one that has been opened since.
        stack(workspace.state());
        // One that comes up beside the main window when the desk is set up does not call the user away.
        if (worked != null && widget.isUndocked()) worked.requestFocus();
    }

    /** Builds the windows beside the main window at once; they are on screen also while another perspective is shown. */
    public void showOutside() {
        workspace.state().outside().forEach(panel -> registry.queue().now(panel.panelId()));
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
        List<Node> stacked = windows();
        Node top = stacked.isEmpty() ? null : stacked.getLast();
        boolean stageFocused = entries.values().stream().anyMatch(entry -> entry.widget().isWindowFocused());
        List<TaskbarWindow> windows = new ArrayList<>();
        List<MinimizedWindow> parked = new ArrayList<>();
        // In the order they were opened, not in the one they were built in.
        for (PanelState state : workspace.state().panels()) {
            String id = state.panelId();
            Entry entry = entries.get(id);
            ComingWindow place = coming.get(id);
            if (entry == null && place == null) continue;
            String title = entry == null ? state.label() : entry.panel().title().getValue();
            WindowState windowState = windowState(entry == null ? place : entry.widget(), state, stacked, top, stageFocused);
            windows.add(new TaskbarWindow(id, state.label(), PerspectiveView.icon(state.face()), title, windowState));
            if (windowState == WindowState.MINIMIZED) parked.add(new MinimizedWindow(id, state.kind(), title));
        }
        if (!windows.equals(taskbar)) taskbar.setAll(windows);
        if (!parked.equals(minimized)) minimized.setAll(parked);
    }

    /** Minimized beats everything; an undocked stage knows its own focus; docked frames follow the stacking order. */
    private static WindowState windowState(Region window, PanelState state, List<Node> stacked, Node top, boolean stageFocused) {
        if (state.minimized()) return WindowState.MINIMIZED;
        if (window instanceof DockWidget widget && widget.isUndocked()) return widget.isWindowFocused() ? WindowState.FOCUSED : WindowState.VISIBLE;
        int index = stacked.indexOf(window);
        if (index < 0) return WindowState.VISIBLE;
        if (window == top && !stageFocused) return WindowState.FOCUSED;
        List<WindowOcclusion.Rect> above = stacked.subList(index + 1, stacked.size()).stream().map(PanelHost::rect).toList();
        return WindowOcclusion.isCovered(rect(window), above) ? WindowState.COVERED : WindowState.VISIBLE;
    }

    private static WindowOcclusion.Rect rect(Node window) {
        return new WindowOcclusion.Rect(window.getLayoutX(), window.getLayoutY(), ((Region) window).getWidth(), ((Region) window).getHeight());
    }

    /** The window's menu: what its panel offers, where to put it, the help. */
    private List<MenuItem> options(String panelId) {
        List<MenuItem> items = new ArrayList<>(entries.get(panelId).panel().options());
        items.add(new SeparatorMenuItem());
        if (tabs != null) items.addAll(tabs.ofWindow(panelId));
        items.add(dockMenu(panelId));
        demo.ui.fx.research.school.SchoolHelp.addTo(items, registry.state(panelId).entry());
        return items;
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
        boolean before = applying;
        // Its own window closes because it is gone from here, not because the user put it back into the main window.
        applying = true;
        try {
            entry.widget().closeDetachedWindow();
        } finally {
            applying = before;
        }
        removeWidget(entry.widget());
        PanelRegistry.detach(entry.panel().node());
        refreshTaskbar();
    }

    public void closeAll() {
        events.close();
        snapSettings.close();
        areaSettled.stop();
        for (String id : new ArrayList<>(coming.keySet())) forget(id);
        for (String id : new ArrayList<>(entries.keySet())) dispose(id);
    }
}
