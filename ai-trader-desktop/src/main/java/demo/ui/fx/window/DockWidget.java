package demo.ui.fx.window;

import com.aresstack.aitrader.application.workspace.WindowPlacement;
import demo.ui.fx.ui.PanelHeader;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A freely movable and resizable internal widget that lives inside a {@link DockPane}.
 * <p>
 * The bar at the top ({@link PanelHeader}) carries the title, what the widget's content puts there and the window's
 * buttons. A double click on it maximizes the widget. The same bar is shown while the widget is docked and in a
 * window of its own.
 */
public class DockWidget extends Region {

    private static final double BAR_HEIGHT = demo.ui.fx.ui.Ui.HEADER_HEIGHT;
    private static final double STATUS_HEIGHT = 20;
    private static final double RESIZE_MARGIN = 8;
    private static final double SNAP_DISTANCE = 15;
    /** So much is seen of a window that hangs over a place where it can be let go. */
    private static final double OVER_TARGET = 0.55;
    /** How far the title bar of a maximized window is pulled before the window comes off. */
    private static final double RESTORE_PULL = 8;
    /** No window gets smaller than this, however small its share of the area is. Its title bar may need more, see {@link #leastWidth}. */
    public static final double MIN_WIDTH = 200;
    public static final double MIN_HEIGHT = 120;
    /** Nobody makes a window this small: its size got lost. */
    private static final double NO_SIZE = 100;

    private String title;
    private final Node content;

    private final PanelHeader actionBar;
    private final Label statusTextLabel;
    private final HBox statusBar;

    private final demo.ui.fx.ui.IconButton dockUndockLabel;
    private final demo.ui.fx.ui.IconButton closeLabel;
    private final demo.ui.fx.ui.IconButton refreshLabel;
    private final demo.ui.fx.ui.IconButton maximizeLabel;
    private final demo.ui.fx.ui.IconButton minimizeLabel;
    private boolean maximized;
    private Runnable onMinimize;
    private DragDock dragDock;
    private SnapZones snapZones;
    private final SnapGesture gesture = new SnapGesture();
    private boolean dragCancelled;
    private javafx.event.EventHandler<javafx.scene.input.KeyEvent> dragEscape;
    private Geometry restoreGeometry;
    private double leastContentWidth = MIN_WIDTH;
    private java.util.function.Consumer<Geometry> onGeometryChanged;
    private java.util.function.Consumer<Boolean> onDockingChanged;
    private java.util.function.Consumer<Boolean> onMaximizedChanged;

    private Runnable onClose;
    private Runnable onRefresh;
    private Supplier<List<MenuItem>> options = List::of;

    // undock state
    private boolean undocked = false;
    private Stage undockedStage;
    private Runnable onWindowFocusChanged;
    private Runnable onWorkedIn;
    private Consumer<KeyEvent> onKey = event -> { };
    private DockPane dockedParent;
    private double dockedX, dockedY, dockedW, dockedH;
    private Supplier<WindowPlacement> lastOutside = () -> null;
    private Consumer<WindowPlacement> onPlacedOutside = place -> { };
    /** Runs until the window of its own has come to rest. */
    private final PauseTransition outsideSettled = new PauseTransition(Duration.millis(400));
    /** Where that window goes back to when it no longer fills its screen; null while it does not. */
    private WindowPlacement beforeFilling;

    // drag state
    private double dragStartX, dragStartY;
    private double dragOffsetX, dragOffsetY;

    // resize state
    private enum ResizeEdge {NONE, N, S, E, W, NE, NW, SE, SW }
    private ResizeEdge resizeEdge = ResizeEdge.NONE;
    /** Where on the title bar's height the running drag gripped it. */
    private double gripY;
    private double resizeStartX, resizeStartY;
    private double resizeStartLayoutX, resizeStartLayoutY;
    private double resizeStartW, resizeStartH;

    public DockWidget(String title, Node content) {
        this.title = title;
        this.content = new demo.ui.fx.ui.FittedContent(content);

        // ── Action bar ───────────────────────────────────────────
        refreshLabel = icon(demo.ui.fx.toolwindow.Icons.REFRESH, "Aktualisieren");
        refreshLabel.setOnAction(e -> {
            if (onRefresh != null) onRefresh.run();
        });

        dockUndockLabel = icon(demo.ui.fx.toolwindow.Icons.UNDOCK, "Abdocken");
        dockUndockLabel.setOnAction(e -> {
            if (undocked) redock();
            else undock();
        });

        closeLabel = icon(demo.ui.fx.toolwindow.Icons.CLOSE, "Schließen");
        closeLabel.setOnAction(e -> {
            if (undocked) redock();
            if (onClose != null) onClose.run();
        });

        maximizeLabel = icon(demo.ui.fx.toolwindow.Icons.EXPAND, "Maximieren");
        maximizeLabel.setOnAction(e -> toggleMaximized());
        minimizeLabel = icon(demo.ui.fx.toolwindow.Icons.MINIMIZE, "Minimieren (in die Statusleiste)");
        minimizeLabel.setId("window-minimize");
        minimizeLabel.setOnAction(e -> {
            if (onMinimize != null) onMinimize.run();
        });
        // Without a handler there is nowhere to park the window, so the button stays hidden.
        show(minimizeLabel, false);

        // Closing at the end and minimizing right beside it, in every window and at every width.
        actionBar = new PanelHeader(title);
        actionBar.addButton(refreshLabel, PanelHeader.Stays.WITH_ROOM);
        actionBar.addButton(dockUndockLabel, PanelHeader.Stays.WITH_ROOM);
        actionBar.addButton(maximizeLabel, PanelHeader.Stays.WITH_ROOM);
        actionBar.addButton(minimizeLabel, PanelHeader.Stays.ALWAYS);
        actionBar.addButton(closeLabel, PanelHeader.Stays.ALWAYS);

        // ── Status bar ───────────────────────────────────────────
        statusTextLabel = new Label();
        statusBar = new HBox(statusTextLabel);
        statusBar.getStyleClass().add("panel-status");
        statusBar.setVisible(false);
        statusBar.setManaged(false);
        statusBar.setPrefHeight(STATUS_HEIGHT);
        statusBar.setMinHeight(STATUS_HEIGHT);
        statusBar.setMaxHeight(STATUS_HEIGHT);
        statusBar.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(actionBar, this.content, statusBar);
        getStyleClass().add("panel-frame");
        setManaged(false);
        // The shadow counts to the bounds: by them the window would take the clicks at the edges of its neighbours.
        setPickOnBounds(false);

        setupDrag();
        setupResize();
        // A filter: the widget's own handlers and those of its content may consume the press.
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> workedIn());
    }

    /** The shadow is painted around the window, but the mouse on it is on whatever lies below. */
    @Override public boolean contains(double x, double y) {
        return x >= 0 && y >= 0 && x < getWidth() && y < getHeight();
    }

    private static demo.ui.fx.ui.IconButton icon(String path, String tooltip) {
        return new demo.ui.fx.ui.IconButton(path, tooltip);
    }

    // ── Geometry, maximize and docking callbacks ─────────────────

    /** Bounds within the dock pane: x, y, width, height. */
    public record Geometry(double x, double y, double width, double height) { }

    public Geometry geometry() {
        return maximized ? restoreGeometry : new Geometry(getLayoutX(), getLayoutY(), getWidth(), getHeight());
    }

    public void setGeometry(Geometry geometry) {
        if (geometry == null) return;
        setLayoutX(geometry.x());
        setLayoutY(geometry.y());
        setPrefWidth(geometry.width());
        setPrefHeight(geometry.height());
        resize(geometry.width(), geometry.height());
        keepInView();
    }

    /** How narrow the user can make the window: what always stays in its title bar and the content still have room. */
    public double leastWidth() {
        return Math.max(leastContentWidth, Math.ceil(actionBar.leastWidth()));
    }

    /** With less room than this the content of the window is of no use any more. */
    public void setLeastContentWidth(double width) {
        leastContentWidth = Math.max(MIN_WIDTH, width);
    }

    /** How much of the title bar always stays inside the pane, so that the window can be grabbed. */
    private static final double GRIP_IN_VIEW = 120;

    /**
     * A docked window never leaves the pane entirely: it keeps a usable size, its title bar stays
     * below the pane's top edge and a grip's width of it inside the pane, whatever a stored place,
     * a drag or a smaller main window would otherwise make of it. Returns whether it had to move.
     */
    public boolean keepInView() {
        if (undocked || maximized || !(getParent() instanceof Region pane)) return false;
        double paneW = pane.getWidth(), paneH = pane.getHeight();
        if (paneW <= 0 || paneH <= 0) return false;
        double w = getPrefWidth() > 0 ? getPrefWidth() : getWidth();
        double h = getPrefHeight() > 0 ? getPrefHeight() : getHeight();
        double fitW = w < MIN_WIDTH ? Math.min(w < NO_SIZE ? 600 : MIN_WIDTH, paneW) : w;
        double fitH = h < MIN_HEIGHT ? Math.min(h < NO_SIZE ? 450 : MIN_HEIGHT, paneH) : h;
        double x = inViewX(getLayoutX(), fitW, paneW);
        double y = inViewY(getLayoutY(), paneH);
        if (fitW == w && fitH == h && x == getLayoutX() && y == getLayoutY()) return false;
        setLayoutX(x);
        setLayoutY(y);
        setPrefWidth(fitW);
        setPrefHeight(fitH);
        resize(fitW, fitH);
        return true;
    }

    private static double inViewX(double x, double width, double paneWidth) {
        double grip = Math.min(GRIP_IN_VIEW, Math.min(width, paneWidth));
        return Math.max(grip - width, Math.min(x, paneWidth - grip));
    }

    private static double inViewY(double y, double paneHeight) {
        return Math.max(0, Math.min(y, Math.max(0, paneHeight - BAR_HEIGHT)));
    }

    /** Notified after the user moved or resized the widget. */
    public void setOnGeometryChanged(java.util.function.Consumer<Geometry> handler) {
        onGeometryChanged = handler;
    }

    public void setOnDockingChanged(java.util.function.Consumer<Boolean> handler) {
        onDockingChanged = handler;
    }

    public void setOnMaximizedChanged(java.util.function.Consumer<Boolean> handler) {
        onMaximizedChanged = handler;
    }

    /** Called by the minimize button; the host parks the window and later brings it back. */
    public void setOnMinimize(Runnable handler) {
        onMinimize = handler;
        show(minimizeLabel, handler != null && !undocked);
    }

    private static void show(Node button, boolean shown) {
        button.setVisible(shown);
        button.setManaged(shown);
    }

    /** Snap zones of the central area, shown while a title-bar drag holds the second mouse button. */
    public interface SnapZones {
        void show();

        /** Highlight the zone under the pointer; true when there is one. */
        boolean hover(double sceneX, double sceneY);

        /** Snap the widget into the zone under the pointer; true when one took it. */
        boolean drop(double sceneX, double sceneY);

        void hide();
    }

    /**
     * Where the widget can go besides a place in the pane while it is moved by its title bar, e.g. to the side or into another
     * window. Points are those of the screen.
     */
    public interface DragDock {
        /** Highlight the target under the pointer; true when there is one. */
        boolean hover(double screenX, double screenY);

        /** Take the widget at the pointer; true when a target accepted it. */
        boolean drop(double screenX, double screenY);

        /** Remove any highlight; the drag ended without a docking. */
        void cancel();
    }

    public void setSnapZones(SnapZones value) {
        snapZones = value;
    }

    public void setDragDock(DragDock value) {
        dragDock = value;
    }

    /** The title bar, which goes along into a window of its own. */
    public PanelHeader bar() {
        return actionBar;
    }

    public boolean isUndocked() {
        return undocked;
    }

    /**
     * The window of its own remembers its place on the screens.
     *
     * @param last   asked for the place it had the last time when it leaves the main window; null when nobody knows one
     * @param placed told where it stands whenever it has come to rest
     */
    public void setOutside(Supplier<WindowPlacement> last, Consumer<WindowPlacement> placed) {
        lastOutside = last;
        onPlacedOutside = placed;
    }

    /** Where the window of its own stands on the screens; null while the widget is docked. */
    public WindowPlacement outside() {
        if (undockedStage == null) return null;
        return beforeFilling != null ? new WindowPlacement(beforeFilling.x(), beforeFilling.y(), beforeFilling.width(), beforeFilling.height(), true)
                : new WindowPlacement(undockedStage.getX(), undockedStage.getY(), undockedStage.getWidth(), undockedStage.getHeight(), false);
    }

    /** The window of the system the widget is in: its own one, or that of the program; null while it is in none. */
    public Window window() {
        return undocked ? undockedStage : getScene() == null ? null : getScene().getWindow();
    }

    public boolean isMaximized() {
        return maximized;
    }

    /** Fill the dock pane; restore returns to the previous bounds. */
    public void setMaximized(boolean value) {
        if (value == maximized) return;
        if (value) {
            // A window that was never laid out has no place to return to; keepInView() gives it one on restore.
            restoreGeometry = new Geometry(getLayoutX(), getLayoutY(), Math.max(getWidth(), getPrefWidth()), Math.max(getHeight(), getPrefHeight()));
            maximized = true;
            resizeEdge = ResizeEdge.NONE;
            setCursor(Cursor.DEFAULT);
            fillParent();
            bringToFront();
        } else {
            maximized = false;
            setGeometry(restoreGeometry);
        }
        maximizeLabel.setIcon(maximized ? demo.ui.fx.toolwindow.Icons.RESTORE : demo.ui.fx.toolwindow.Icons.EXPAND);
        maximizeLabel.setTooltipText(maximized ? "Wiederherstellen" : "Maximieren");
        if (onMaximizedChanged != null) onMaximizedChanged.accept(maximized);
    }

    private void toggleMaximized() {
        setMaximized(!maximized);
    }

    /** Keep a maximized widget glued to the pane bounds. */
    public void fillParent() {
        if (!maximized) return;
        setGeometry(new Geometry(0, 0, parentWidth(), parentHeight()));
    }

    public void undockNow() {
        undock();
    }

    public void redockNow() {
        redock();
    }

    private void geometryChanged() {
        if (!maximized && onGeometryChanged != null) {
            onGeometryChanged.accept(new Geometry(getLayoutX(), getLayoutY(), getWidth(), getHeight()));
        }
    }

    public void closeDetachedWindow() {
        if (undocked) redock();
    }

    @Override
    public boolean isResizable() {
        return true;
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        actionBar.resizeRelocate(0, 0, w, BAR_HEIGHT);
        double statusH = statusTextLabel.getText() != null && !statusTextLabel.getText().isEmpty() ? STATUS_HEIGHT : 0;
        statusBar.setVisible(statusH > 0);
        statusBar.resizeRelocate(0, h - statusH, w, statusH);
        content.resizeRelocate(0, BAR_HEIGHT, w, Math.max(0, h - BAR_HEIGHT - statusH));
    }

    /** What the content puts into the title bar, see {@link PanelHeader#setContent}. It stays there in a window of its own, too. */
    public void setHeaderContent(Node centre, List<Node> besideTitle, List<Node> ownControls) {
        actionBar.setContent(centre, besideTitle, ownControls);
    }

    /** @param options what the options menu offers; asked every time, because it depends on what the window shows */
    public void setOptions(Supplier<List<MenuItem>> options) {
        this.options = options;
        actionBar.setOptions(options);
    }

    /** What the options menu offers right now, without what is only there because it has no room in the bar. */
    public List<MenuItem> options() {
        return options.get();
    }

    public void setOnClose(Runnable onClose) {
        this.onClose = onClose;
    }

    public void setOnRefresh(Runnable onRefresh) {
        this.onRefresh = onRefresh;
    }

    /**
     * The whole title as one text. The bar shows it as it is, unless something stands before the window's name
     * there, see {@link #setTitleLead}; the window of its own the widget can live in always has this text.
     */
    public void setTitle(String newTitle) {
        this.title = newTitle;
        if (!actionBar.hasTitleLead()) actionBar.setTitle(newTitle);
        if (undockedStage != null) {
            undockedStage.setTitle(newTitle);
        }
    }

    /** What opens below the window's name while the mouse rests on it, see {@link demo.ui.fx.ui.WindowTitle#setCard}. */
    public void setTitleCard(Supplier<? extends Node> card) {
        actionBar.setTitleCard(card);
    }

    /** What stands before the window's name in the bar, and that name. */
    public void setTitleLead(Node lead, ObservableValue<String> name) {
        actionBar.setTitleLead(lead);
        actionBar.titleProperty().bind(name);
    }

    public void setStatusText(String text) {
        statusTextLabel.setText(text == null ? "" : text);
        requestLayout();
    }

    public String getTitle() {
        return title;
    }

    public void bringToFront() {
        toFront();
        keepInView();
        if (undocked && undockedStage != null) {
            undockedStage.setIconified(false);
            undockedStage.toFront();
            undockedStage.requestFocus();
        }
    }

    /** True while this widget lives in its own stage and that stage has the focus. */
    public boolean isWindowFocused() {
        return undocked && undockedStage != null && undockedStage.isFocused();
    }

    /** Called when the user presses the mouse anywhere in the window, in the centre as well as in its own stage. */
    public void setOnWorkedIn(Runnable handler) {
        onWorkedIn = handler;
    }

    private void workedIn() {
        if (onWorkedIn != null) onWorkedIn.run();
    }

    /** Called when the focus of the undocked stage changes; the task bar follows the state. */
    public void setOnWindowFocusChanged(Runnable handler) {
        onWindowFocusChanged = handler;
    }

    /** Hears of every key first while the widget has a window of its own; there the keys of the program do nothing. */
    public void setOnKey(Consumer<KeyEvent> handler) {
        onKey = handler;
    }

    // ── Helpers ───────────────────────────────────────────────────

    private double parentWidth() {
        return getParent() instanceof Region r ? r.getWidth() : 800;
    }

    private double parentHeight() {
        return getParent() instanceof Region r ? r.getHeight() : 600;
    }

    private ObservableList<Node> siblings() {
        return getParent() instanceof Pane p ? p.getChildren() : javafx.collections.FXCollections.emptyObservableList();
    }

    private void updateDockIcon() {
        dockUndockLabel.setIcon(undocked ? demo.ui.fx.toolwindow.Icons.DOCK : demo.ui.fx.toolwindow.Icons.UNDOCK);
        dockUndockLabel.setTooltipText(undocked ? "Eindocken" : "Abdocken");
    }

    // ── Drag (action bar) ────────────────────────────────────────

    private void setupDrag() {
        actionBar.setCursor(Cursor.MOVE);

        actionBar.setOnMouseClicked(e -> {
            // Two quick clicks on a button are two clicks on that button.
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && !undocked && !PanelHeader.onControl(e.getTarget())) {
                toggleMaximized();
                e.consume();
            }
        });
        // No context menu pops up from the second button while it toggles the zones of a drag.
        actionBar.addEventFilter(javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED, e -> {
            if (gesture.dragging()) e.consume();
        });

        // The buttons are the logical ones: a left-handed mouse setting swaps them in the system, not here.
        actionBar.setOnMousePressed(e -> {
            // The window of its own is moved by the bar around this one.
            if (undocked) return;
            if (e.getButton() == MouseButton.SECONDARY) {
                // During a drag the second button toggles the snap zones; it never resets or ends the drag.
                if (snapZones == null || maximized) return;
                boolean wasDragging = gesture.dragging();
                SnapGesture.Result result = gesture.secondaryPressed(e.isPrimaryButtonDown());
                if (result == SnapGesture.Result.IGNORED) return;
                if (!wasDragging) installEscape();
                if (result == SnapGesture.Result.ZONES_SHOWN) {
                    snapZones.show();
                    snapZones.hover(e.getSceneX(), e.getSceneY());
                } else {
                    snapZones.hide();
                }
                e.consume();
                return;
            }
            if (e.getButton() != MouseButton.PRIMARY) return;
            gesture.primaryPressed();
            if (e.getClickCount() >= 2) return;
            bringToFront();
            dragStartX = getLayoutX();
            dragStartY = getLayoutY();
            dragOffsetX = e.getScreenX();
            dragOffsetY = e.getScreenY();
            gripY = actionBar.sceneToLocal(e.getSceneX(), e.getSceneY()).getY();
            dragCancelled = false;
            if (maximized) return;
            e.consume();
        });

        actionBar.setOnMouseReleased(e -> {
            if (e.getButton() != MouseButton.PRIMARY) {
                // Releasing the second button keeps the zones as they are; only the first button ends the drag.
                gesture.secondaryReleased();
                if (gesture.dragging()) e.consume();
                return;
            }
            SnapGesture.Result result = gesture.primaryReleased();
            endDrag();
            if (dragCancelled) {
                dragCancelled = false;
                return;
            }
            if (result == SnapGesture.Result.DROPPED_IN_ZONE) {
                // Dropped with the zones shown: the host snaps the window and reports its geometry.
                if (snapZones != null && snapZones.drop(e.getSceneX(), e.getSceneY())) return;
            }
            if (result != SnapGesture.Result.IGNORED && dragDock != null && !undocked && dragDock.drop(e.getScreenX(), e.getScreenY())) {
                // The panel now lives in a slot; its floating frame stays as it was before the drag.
                if (!maximized) {
                    setLayoutX(dragStartX);
                    setLayoutY(dragStartY);
                }
                return;
            }
            if (!maximized) geometryChanged();
        });
        actionBar.setOnMouseDragged(e -> {
            if (dragCancelled || undocked) return;
            if (gesture.dragged(e.isPrimaryButtonDown()) == SnapGesture.Result.DRAG_STARTED) installEscape();
            if (!gesture.dragging()) return;
            boolean overZone = gesture.zonesShown() && snapZones != null && snapZones.hover(e.getSceneX(), e.getSceneY());
            if (overZone && dragDock != null) dragDock.cancel();
            boolean overTarget = !overZone && dragDock != null && dragDock.hover(e.getScreenX(), e.getScreenY());
            if (maximized) {
                e.consume();
                // Over a slot the window is about to dock; it stays as it is until it is dropped.
                if (overZone || overTarget || !pulledOff(e)) return;
                restoreUnderPointer(e);
            }
            double dx = e.getScreenX() - dragOffsetX;
            double dy = e.getScreenY() - dragOffsetY;
            double newX = overTarget ? dragStartX + dx : snapX(dragStartX + dx, getWidth());
            double newY = overTarget ? dragStartY + dy : snapY(dragStartY + dy, getHeight());
            setLayoutX(inViewX(newX, getWidth(), parentWidth()));
            setLayoutY(inViewY(newY, parentHeight()));
            setOpacity(overTarget ? OVER_TARGET : 1);
            e.consume();
        });
    }

    /** A click with a shaky hand is not a drag: a maximized window comes off only after a clear pull. */
    private boolean pulledOff(MouseEvent e) {
        return Math.hypot(e.getScreenX() - dragOffsetX, e.getScreenY() - dragOffsetY) >= RESTORE_PULL;
    }

    /**
     * Pulled by its title bar, a maximized window returns to its earlier size and follows the
     * pointer from there, the grip at the same relative place of the bar, as desktop windows do.
     */
    private void restoreUnderPointer(MouseEvent e) {
        javafx.geometry.Point2D inBar = actionBar.sceneToLocal(e.getSceneX(), e.getSceneY());
        double share = actionBar.getWidth() <= 0 ? 0.5 : Math.max(0, Math.min(1, inBar.getX() / actionBar.getWidth()));
        double pointerX = getLayoutX() + inBar.getX();
        double pointerY = getLayoutY() + inBar.getY();
        setMaximized(false);
        double width = getPrefWidth() > 0 ? getPrefWidth() : getWidth();
        setLayoutX(Math.max(0, Math.min(pointerX - share * width, Math.max(0, parentWidth() - width))));
        setLayoutY(Math.max(0, pointerY - gripY));
        dragStartX = getLayoutX();
        dragStartY = getLayoutY();
        dragOffsetX = e.getScreenX();
        dragOffsetY = e.getScreenY();
    }

    /** Escape aborts a running title-bar drag and puts the widget back where it started. */
    private void installEscape() {
        if (getScene() == null || dragEscape != null) return;
        dragEscape = key -> {
            if (key.getCode() != javafx.scene.input.KeyCode.ESCAPE || gesture.escape() == SnapGesture.Result.IGNORED) return;
            dragCancelled = true;
            if (!maximized) {
                setLayoutX(dragStartX);
                setLayoutY(dragStartY);
            }
            endDrag();
            key.consume();
        };
        getScene().addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, dragEscape);
    }

    private void endDrag() {
        setOpacity(1);
        if (snapZones != null) snapZones.hide();
        gesture.reset();
        if (dragDock != null) dragDock.cancel();
        if (dragEscape != null && getScene() != null) {
            getScene().removeEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, dragEscape);
        }
        dragEscape = null;
    }

    // ── Resize (edges & corners) ─────────────────────────────────

    private void setupResize() {
        setOnMouseMoved(this::updateResizeCursor);

        setOnMousePressed(e -> {
            if (resizeEdge != ResizeEdge.NONE) {
                bringToFront();
                resizeStartX = e.getScreenX();
                resizeStartY = e.getScreenY();
                resizeStartLayoutX = getLayoutX();
                resizeStartLayoutY = getLayoutY();
                resizeStartW = getWidth();
                resizeStartH = getHeight();
                e.consume();
            } else {
                bringToFront();
            }
        });

        setOnMouseDragged(e -> {
            if (resizeEdge == ResizeEdge.NONE) return;
            double dx = e.getScreenX() - resizeStartX;
            double dy = e.getScreenY() - resizeStartY;

            double newX = resizeStartLayoutX;
            double newY = resizeStartLayoutY;
            double newW = resizeStartW;
            double newH = resizeStartH;
            double leastW = Math.min(leastWidth(), resizeStartW);

            switch (resizeEdge) {
                case E:
                case NE:
                case SE:
                    newW = Math.max(leastW, resizeStartW + dx);
                    break;
                default: break;
            }
            switch (resizeEdge) {
                case W: case NW: case SW:
                    double dw = Math.min(dx, resizeStartW - leastW);
                    newX = resizeStartLayoutX + dw;
                    newW = resizeStartW - dw;
                    break;
                default: break;
            }
            switch (resizeEdge) {
                case S:
                case SE:
                case SW:
                    newH = Math.max(MIN_HEIGHT, resizeStartH + dy);
                    break;
                default: break;
            }
            switch (resizeEdge) {
                case N: case NE: case NW:
                    double dh = Math.min(dy, resizeStartH - MIN_HEIGHT);
                    newY = resizeStartLayoutY + dh;
                    newH = resizeStartH - dh;
                    break;
                default: break;
            }

            // Snap edges during resize
            double freeX = newX, freeW = newW;
            double pW = parentWidth();
            double pH = parentHeight();

            // Snap right edge to container right
            if (Math.abs((newX + newW) - pW) < SNAP_DISTANCE) newW = pW - newX;
            // Snap bottom edge to container bottom
            if (Math.abs((newY + newH) - pH) < SNAP_DISTANCE) newH = pH - newY;
            // Snap left edge to container left (when resizing from left)
            if (Math.abs(newX) < SNAP_DISTANCE) {
                newW += newX;
                newX = 0;
            }
            // Snap top edge to container top (when resizing from top)
            if (Math.abs(newY) < SNAP_DISTANCE) {
                newH += newY;
                newY = 0;
            }

            // Snap resize edges to sibling widget edges
            for (Node sibling : siblings()) {
                if (sibling == this || !(sibling instanceof DockWidget other)) continue;
                double oLeft = other.getLayoutX();
                double oRight = oLeft + other.getWidth();
                double oTop = other.getLayoutY();
                double oBottom = oTop + other.getHeight();

                double myRight = newX + newW;
                double myBottom = newY + newH;

                // Right edge → sibling left
                if (Math.abs(myRight - oLeft) < SNAP_DISTANCE) newW = oLeft - newX;
                // Right edge → sibling right
                if (Math.abs(myRight - oRight) < SNAP_DISTANCE) newW = oRight - newX;
                // Bottom edge → sibling top
                if (Math.abs(myBottom - oTop) < SNAP_DISTANCE) newH = oTop - newY;
                // Bottom edge → sibling bottom
                if (Math.abs(myBottom - oBottom) < SNAP_DISTANCE) newH = oBottom - newY;
                // Left edge → sibling right
                if (Math.abs(newX - oRight) < SNAP_DISTANCE) {
                    newW += newX - oRight;
                    newX = oRight;
                }
                // Left edge → sibling left
                if (Math.abs(newX - oLeft) < SNAP_DISTANCE) {
                    newW += newX - oLeft;
                    newX = oLeft;
                }
                // Top edge → sibling bottom
                if (Math.abs(newY - oBottom) < SNAP_DISTANCE) {
                    newH += newY - oBottom;
                    newY = oBottom;
                }
                // Top edge → sibling top
                if (Math.abs(newY - oTop) < SNAP_DISTANCE) {
                    newH += newY - oTop;
                    newY = oTop;
                }
            }

            // An edge nearby does not pull the window below its least width.
            if (newW < leastW) {
                newX = freeX;
                newW = freeW;
            }

            setLayoutX(newX);
            setLayoutY(newY);
            setPrefWidth(newW);
            setPrefHeight(newH);
            resize(newW, newH);
            e.consume();
        });

        setOnMouseReleased(e -> {
            if (resizeEdge != ResizeEdge.NONE) {
                geometryChanged();
                e.consume();
            }
        });
    }

    private void updateResizeCursor(MouseEvent e) {
        // A maximized window fills the area; its edges are not handles.
        ResizeEdge edge = maximized ? ResizeEdge.NONE : detectEdge(e.getX(), e.getY());
        resizeEdge = edge;
        switch (edge) {
            case N:
                setCursor(Cursor.N_RESIZE);
                break;
            case S:
                setCursor(Cursor.S_RESIZE);
                break;
            case E:
                setCursor(Cursor.E_RESIZE);
                break;
            case W:
                setCursor(Cursor.W_RESIZE);
                break;
            case NE:
                setCursor(Cursor.NE_RESIZE);
                break;
            case NW:
                setCursor(Cursor.NW_RESIZE);
                break;
            case SE:
                setCursor(Cursor.SE_RESIZE);
                break;
            case SW:
                setCursor(Cursor.SW_RESIZE);
                break;
            default:
                setCursor(Cursor.DEFAULT); break;
        }
    }

    private ResizeEdge detectEdge(double x, double y) {
        double w = getWidth();
        double h = getHeight();
        boolean top = y < RESIZE_MARGIN;
        boolean bottom = y > h - RESIZE_MARGIN;
        boolean left = x < RESIZE_MARGIN;
        boolean right = x > w - RESIZE_MARGIN;

        if (top && left) return ResizeEdge.NW;
        if (top && right) return ResizeEdge.NE;
        if (bottom && left) return ResizeEdge.SW;
        if (bottom && right) return ResizeEdge.SE;
        if (top) return ResizeEdge.N;
        if (bottom) return ResizeEdge.S;
        if (left) return ResizeEdge.W;
        if (right) return ResizeEdge.E;
        return ResizeEdge.NONE;
    }

    // ── Undock / Redock ──────────────────────────────────────────

    private void undock() {
        if (undocked) return;
        if (!(getParent() instanceof DockPane dp)) return;

        dockedParent = dp;
        if (maximized) setMaximized(false);
        WindowPlacement place = ScreenPlaces.seen(lastOutside.get()).orElseGet(() -> placeOverDocked(dp));
        dockedX = getLayoutX();
        dockedY = getLayoutY();
        dockedW = getWidth();
        dockedH = getHeight();

        dp.getChildren().remove(this);

        // Move action bar + content to floating stage
        getChildren().remove(actionBar);
        getChildren().remove(content);

        // Build custom title bar with window controls (same style as main window)
        Button winMax = windowButton("max", "Maximieren");
        Button winMin = windowButton("min", "Minimieren");
        Button winClose = windowButton("close", "Zurück ins Hauptfenster");
        winClose.getStyleClass().add("win-close");

        // In the same order as in the bar of a docked window.
        HBox winControls = new HBox(winMax, winMin, winClose);
        winControls.setAlignment(Pos.CENTER);

        HBox topBar = new HBox(4, actionBar, winControls);
        HBox.setHgrow(actionBar, Priority.ALWAYS);
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.setPadding(new Insets(3, 4, 3, 0));
        topBar.getStyleClass().add("title-bar");
        topBar.setViewOrder(-1); // what hangs out of the bar stays above the content

        BorderPane root = new BorderPane();
        root.setTop(topBar);
        root.setCenter(content);
        root.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> workedIn());

        undockedStage = new Stage();
        undockedStage.initStyle(StageStyle.UNDECORATED);
        Scene scene = new Scene(root, place.width(), place.height());
        if (dp.getScene() != null) scene.getStylesheets().addAll(dp.getScene().getStylesheets());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> onKey.accept(event));
        undockedStage.setScene(scene);
        undockedStage.setTitle(title);
        undockedStage.setOnCloseRequest(e -> {
            e.consume();
            redock();
        });

        // Window controls actions
        winMin.setOnAction(e -> undockedStage.setIconified(true));
        winMax.setOnAction(e -> fillScreen(beforeFilling == null, winMax));
        winClose.setOnAction(e -> {
            e.consume();
            redock();
        });

        // Drag to move via title bar area; on Windows the first drag event hands the move to the system.
        final double[] dragOff = new double[2];
        final boolean[] nativeDrag = new boolean[1];
        topBar.setOnMousePressed(e -> {
            nativeDrag[0] = false;
            if (isOnBar(e)) {
                dragOff[0] = e.getScreenX() - undockedStage.getX();
                dragOff[1] = e.getScreenY() - undockedStage.getY();
            }
        });
        topBar.setOnMouseDragged(e -> {
            if (!isOnBar(e) || nativeDrag[0]) return;
            if (e.isPrimaryButtonDown() && NativeWindows.handle(undockedStage).isPresent()) {
                nativeDrag[0] = true;
                e.consume();
                moveBySystem();
                return;
            }
            undockedStage.setX(e.getScreenX() - dragOff[0]);
            undockedStage.setY(e.getScreenY() - dragOff[1]);
            hoverOutside(e.getScreenX(), e.getScreenY());
        });
        topBar.setOnMouseReleased(e -> {
            if (!nativeDrag[0] && isOnBar(e) && !e.isStillSincePress()) dropOutside(e.getScreenX(), e.getScreenY());
            nativeDrag[0] = false;
        });
        topBar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && isOnBar(e)) redock();
        });

        undocked = true;
        updateDockIcon();
        // The window has these buttons at its right end.
        show(closeLabel, false);
        show(minimizeLabel, false);
        show(maximizeLabel, false);
        put(undockedStage, place.x(), place.y(), place.width(), place.height());
        undockedStage.show();
        undockedStage.setMinWidth(leastWidth() + winControls.getWidth());
        undockedStage.setMinHeight(MIN_HEIGHT);
        if (place.maximized()) fillScreen(true, winMax);
        NativeWindows.attach(undockedStage);
        followOutside(undockedStage);
        undockedStage.focusedProperty().addListener((observable, oldValue, value) -> {
            if (onWindowFocusChanged != null) onWindowFocusChanged.run();
        });
        if (onDockingChanged != null) onDockingChanged.accept(true);
    }

    /**
     * Windows moves the window and tells nobody of the mouse meanwhile, so the program looks where it is whenever it draws.
     * The call comes back when the user lets go; after Escape the window is back where it was, and that is no place to let
     * it go.
     */
    private void moveBySystem() {
        Stage moved = undockedStage;
        if (moved == null) return;
        double x = moved.getX(), y = moved.getY();
        Robot mouse = new Robot();
        AnimationTimer following = new AnimationTimer() {
            private Point2D last = mouse.getMousePosition();

            @Override public void handle(long now) {
                Point2D pointer = mouse.getMousePosition();
                if (pointer.equals(last)) return;
                last = pointer;
                hoverOutside(pointer.getX(), pointer.getY());
            }
        };
        following.start();
        try {
            NativeWindows.beginMove(moved);
        } finally {
            following.stop();
        }
        if (moved.getX() != x || moved.getY() != y) dropOutside(mouse.getMouseX(), mouse.getMouseY());
        else endOutside();
    }

    /** The window lies over what is under the pointer; the user sees through it where it can be let go. */
    private void hoverOutside(double screenX, double screenY) {
        if (dragDock != null && undockedStage != null) undockedStage.setOpacity(dragDock.hover(screenX, screenY) ? OVER_TARGET : 1);
    }

    private void dropOutside(double screenX, double screenY) {
        endOutside();
        if (dragDock != null && undocked) dragDock.drop(screenX, screenY);
    }

    private void endOutside() {
        if (undockedStage != null) undockedStage.setOpacity(1);
        if (dragDock != null) dragDock.cancel();
    }

    /** Over the place it has in the main window; one that never had any comes up in the middle of the same screen. */
    private WindowPlacement placeOverDocked(DockPane pane) {
        Point2D corner = getWidth() > 0 && getHeight() > 0 ? localToScreen(0, 0) : null;
        if (corner != null) return new WindowPlacement(corner.getX(), corner.getY(), getWidth(), getHeight(), false);
        return ScreenPlaces.middle(pane.getScene() == null ? null : pane.getScene().getWindow(), 640, 480);
    }

    private static void put(Stage stage, double x, double y, double width, double height) {
        stage.setX(x);
        stage.setY(y);
        stage.setWidth(width);
        stage.setHeight(height);
    }

    private void fillScreen(boolean fill, Button button) {
        if (fill) {
            beforeFilling = outside();
            // On the screen the window is on, not on the first one.
            Rectangle2D bounds = ScreenPlaces.screenAt(beforeFilling.x() + beforeFilling.width() / 2, beforeFilling.y() + beforeFilling.height() / 2).getVisualBounds();
            put(undockedStage, bounds.getMinX(), bounds.getMinY(), bounds.getWidth(), bounds.getHeight());
        } else {
            put(undockedStage, beforeFilling.x(), beforeFilling.y(), beforeFilling.width(), beforeFilling.height());
            beforeFilling = null;
        }
        button.setGraphic(createWinIcon(fill ? "restore" : "max"));
        button.getTooltip().setText(fill ? "Wiederherstellen" : "Maximieren");
    }

    /** Tells where the window stands, now and whenever it was moved or made larger or smaller. */
    private void followOutside(Stage stage) {
        outsideSettled.setOnFinished(event -> tellOutside());
        ChangeListener<Object> moved = (observable, before, now) -> outsideSettled.playFromStart();
        stage.xProperty().addListener(moved);
        stage.yProperty().addListener(moved);
        stage.widthProperty().addListener(moved);
        stage.heightProperty().addListener(moved);
        outsideSettled.playFromStart();
    }

    private void tellOutside() {
        // A minimized window reports a place far outside every screen; that is not where the user put it.
        if (undockedStage != null && !undockedStage.isIconified()) onPlacedOutside.accept(outside());
    }

    private static boolean isOnBar(MouseEvent e) {
        return !PanelHeader.onControl(e.getTarget());
    }

    private static Button windowButton(String icon, String tooltip) {
        Button button = new Button();
        button.setGraphic(createWinIcon(icon));
        button.setTooltip(new Tooltip(tooltip));
        button.getStyleClass().add("win-btn");
        button.setFocusTraversable(false);
        return button;
    }

    private static final double WIN_ICON_SIZE = 10;

    private static Node createWinIcon(String type) {
        String path = switch (type) {
            case "min" -> demo.ui.fx.toolwindow.Icons.MINIMIZE;
            case "restore" -> demo.ui.fx.toolwindow.Icons.RESTORE;
            case "close" -> demo.ui.fx.toolwindow.Icons.CLOSE;
            default -> demo.ui.fx.toolwindow.Icons.EXPAND;
        };
        return demo.ui.fx.toolwindow.Icons.of(path, WIN_ICON_SIZE);
    }

    private void redock() {
        if (!undocked || dockedParent == null) return;
        if (outsideSettled.getStatus() == javafx.animation.Animation.Status.RUNNING) {
            outsideSettled.stop();
            tellOutside();
        }

        // Take action bar + content back from stage
        BorderPane root = (BorderPane) undockedStage.getScene().getRoot();
        HBox topBar = (HBox) root.getTop();
        topBar.getChildren().remove(actionBar);
        root.setTop(null);
        root.setCenter(null);

        getChildren().setAll(actionBar, content, statusBar);

        setLayoutX(dockedX);
        setLayoutY(dockedY);
        setPrefWidth(dockedW);
        setPrefHeight(dockedH);
        resize(dockedW, dockedH);
        // Never docked before, it has no place here yet; whoever gives it one shows it.
        if (dockedW <= 0 || dockedH <= 0) setVisible(false);

        dockedParent.getChildren().add(this);
        bringToFront();

        undockedStage.close();
        undockedStage = null;
        beforeFilling = null;
        undocked = false;
        updateDockIcon();
        show(closeLabel, true);
        show(minimizeLabel, onMinimize != null);
        show(maximizeLabel, true);
        if (onDockingChanged != null) onDockingChanged.accept(false);
    }

    // ── Snapping ─────────────────────────────────────────────────

    private double snapX(double x, double w) {
        double pW = parentWidth();
        double right = x + w;

        // Snap left edge to container left
        if (Math.abs(x) < SNAP_DISTANCE) x = 0;
        // Snap right edge to container right
        if (Math.abs(right - pW) < SNAP_DISTANCE) x = pW - w;

        for (Node sibling : siblings()) {
            if (sibling == this || !(sibling instanceof DockWidget other)) continue;
            double oLeft = other.getLayoutX();
            double oRight = oLeft + other.getWidth();
            if (Math.abs(x - oRight) < SNAP_DISTANCE && verticalOverlap(other)) x = oRight;
            if (Math.abs(right - oLeft) < SNAP_DISTANCE && verticalOverlap(other)) x = oLeft - w;
            if (Math.abs(x - oLeft) < SNAP_DISTANCE && verticalOverlap(other)) x = oLeft;
            if (Math.abs(right - oRight) < SNAP_DISTANCE && verticalOverlap(other)) x = oRight - w;
        }
        return x;
    }

    private double snapY(double y, double h) {
        double pH = parentHeight();
        double bottom = y + h;

        // Snap top edge to container top
        if (Math.abs(y) < SNAP_DISTANCE) y = 0;
        // Snap bottom edge to container bottom
        if (Math.abs(bottom - pH) < SNAP_DISTANCE) y = pH - h;

        for (Node sibling : siblings()) {
            if (sibling == this || !(sibling instanceof DockWidget other)) continue;
            double oTop = other.getLayoutY();
            double oBottom = oTop + other.getHeight();
            if (Math.abs(y - oBottom) < SNAP_DISTANCE && horizontalOverlap(other)) y = oBottom;
            if (Math.abs(bottom - oTop) < SNAP_DISTANCE && horizontalOverlap(other)) y = oTop - h;
            if (Math.abs(y - oTop) < SNAP_DISTANCE && horizontalOverlap(other)) y = oTop;
            if (Math.abs(bottom - oBottom) < SNAP_DISTANCE && horizontalOverlap(other)) y = oBottom - h;
        }
        return y;
    }

    private boolean verticalOverlap(DockWidget other) {
        double myTop = getLayoutY(), myBottom = myTop + getHeight();
        double oTop = other.getLayoutY(), oBottom = oTop + other.getHeight();
        return myBottom > oTop && myTop < oBottom;
    }

    private boolean horizontalOverlap(DockWidget other) {
        double myLeft = getLayoutX(), myRight = myLeft + getWidth();
        double oLeft = other.getLayoutX(), oRight = oLeft + other.getWidth();
        return myRight > oLeft && myLeft < oRight;
    }
}
