package demo.ui.fx.window;

import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * A freely movable and resizable internal widget that lives inside a {@link DockPane}.
 * <p>
 * The widget has a universal action bar at the top:
 * <ul>
 *   <li>Left side: widget-specific actions (added via {@link #getActionsBox()})</li>
 *   <li>Right side: dock/undock arrow + close button</li>
 * </ul>
 * Double-click on the title bar undocks the widget into a separate window.
 * The same action bar is shown in both docked and undocked state.
 */
public class DockWidget extends Region {

    private static final double BAR_HEIGHT = demo.ui.fx.ui.Ui.HEADER_HEIGHT;
    private static final double STATUS_HEIGHT = 20;
    private static final double RESIZE_MARGIN = 8;
    private static final double SNAP_DISTANCE = 15;
    /** How far the title bar of a maximized window is pulled before the window comes off. */
    private static final double RESTORE_PULL = 8;
    /** No window gets smaller than this, however small its share of the area is. */
    public static final double MIN_WIDTH = 180;
    public static final double MIN_HEIGHT = 120;

    private String title;
    private final Node content;

    /**
     * Left side of the action bar – widgets put their actions here.
     */
    private final HBox actionsBox;
    /**
     * The complete action bar (actions left, controls right).
     */
    private final HBox actionBar;
    private final HBox controlsBox;
    /** The panel's own buttons before the window buttons; only used together with a node in the bar's middle. */
    private final HBox panelControlsBox;

    private final demo.ui.fx.ui.WindowTitle titleLabel;
    private final Label statusTextLabel;
    private final HBox statusBar;

    private final demo.ui.fx.ui.IconButton dockUndockLabel;
    private final demo.ui.fx.ui.IconButton closeLabel;
    private final demo.ui.fx.ui.IconButton refreshLabel;
    private final ContextMenu optionsMenu;
    private final demo.ui.fx.ui.IconButton optionsLabel;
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
    private java.util.function.Consumer<Geometry> onGeometryChanged;
    private java.util.function.Consumer<Boolean> onDockingChanged;
    private java.util.function.Consumer<Boolean> onMaximizedChanged;

    private Runnable onClose;
    private Runnable onRefresh;
    private Runnable onOptions;

    // undock state
    private boolean undocked = false;
    private Stage undockedStage;
    private Runnable onWindowFocusChanged;
    private Runnable onWorkedIn;
    private DockPane dockedParent;
    private double dockedX, dockedY, dockedW, dockedH;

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
        // Title label (left)
        titleLabel = new demo.ui.fx.ui.WindowTitle(title);

        // Left: widget actions
        actionsBox = new HBox(6);
        actionsBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(actionsBox, Priority.ALWAYS);

        // Right: refresh + dock/undock + close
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

        // Options dropdown – single ▼, click opens ContextMenu
        optionsMenu = new ContextMenu();
        optionsLabel = icon(demo.ui.fx.toolwindow.Icons.MORE, "Optionen");
        maximizeLabel = icon(demo.ui.fx.toolwindow.Icons.EXPAND, "Maximieren");
        maximizeLabel.setOnAction(e -> toggleMaximized());
        optionsLabel.setOnAction(e -> {
            options();
            optionsMenu.show(optionsLabel, Side.BOTTOM, 0, 0);
        });
        minimizeLabel = icon(demo.ui.fx.toolwindow.Icons.MINIMIZE, "Minimieren (in die Statusleiste)");
        minimizeLabel.setId("window-minimize");
        minimizeLabel.setOnAction(e -> {
            if (onMinimize != null) onMinimize.run();
        });
        // Without a handler there is nowhere to park the window, so the button stays hidden.
        minimizeLabel.setVisible(false);
        minimizeLabel.setManaged(false);

        controlsBox = new HBox(2, optionsLabel, refreshLabel, minimizeLabel, maximizeLabel, dockUndockLabel, closeLabel);
        controlsBox.setAlignment(Pos.CENTER_RIGHT);

        panelControlsBox = new HBox(2);
        panelControlsBox.setAlignment(Pos.CENTER_RIGHT);
        actionBar = new HBox(4, titleLabel, actionsBox, panelControlsBox, controlsBox);
        actionBar.setAlignment(Pos.CENTER_LEFT);
        actionBar.getStyleClass().add("panel-header");
        actionBar.setPrefHeight(BAR_HEIGHT);
        actionBar.setMinHeight(BAR_HEIGHT);
        actionBar.setMaxHeight(BAR_HEIGHT);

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

        setupDrag();
        setupResize();
        // A filter: the widget's own handlers and those of its content may consume the press.
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> workedIn());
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
        double fitW = w < MIN_WIDTH ? Math.min(600, paneW) : w;
        double fitH = h < MIN_HEIGHT ? Math.min(450, paneH) : h;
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
        boolean shown = handler != null && !undocked;
        minimizeLabel.setVisible(shown);
        minimizeLabel.setManaged(shown);
    }

    /**
     * Docking targets outside the pane, e.g. the side rails, offered while the title bar is
     * dragged. Coordinates are scene coordinates.
     */
    /** Snap zones of the central area, shown while a title-bar drag holds the second mouse button. */
    public interface SnapZones {
        void show();

        /** Highlight the zone under the pointer; true when there is one. */
        boolean hover(double sceneX, double sceneY);

        /** Snap the widget into the zone under the pointer; true when one took it. */
        boolean drop(double sceneX, double sceneY);

        void hide();
    }

    public interface DragDock {
        /** Highlight the target under the pointer; true when there is one. */
        boolean hover(double sceneX, double sceneY);

        /** Take the widget at the pointer; true when a target accepted it. */
        boolean drop(double sceneX, double sceneY);

        /** Remove any highlight; the drag ended without a docking. */
        void cancel();
    }

    public void setSnapZones(SnapZones value) {
        snapZones = value;
    }

    public void setDragDock(DragDock value) {
        dragDock = value;
    }

    public boolean isUndocked() {
        return undocked;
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

    /**
     * Returns the left-side actions area of the action bar.
     * Widgets should add their controls here (buttons, labels, combos etc.).
     */
    public HBox getActionsBox() {
        return actionsBox;
    }

    /**
     * Puts a node of the panel into the middle of the title bar, see {@link demo.ui.fx.ui.HeaderCentre}, and the
     * panel's own buttons before the window buttons, set apart by a line. The bar keeps both when the window
     * leaves the main window.
     */
    public void setHeaderCentre(Node centre, java.util.List<Node> besideTitle, java.util.List<Node> ownControls) {
        actionsBox.getChildren().setAll(besideTitle);
        panelControlsBox.getChildren().setAll(ownControls);
        if (!ownControls.isEmpty()) panelControlsBox.getChildren().add(demo.ui.fx.ui.HeaderCentre.separator());
        demo.ui.fx.ui.HeaderCentre.install(actionBar, titleLabel, actionsBox, centre,
                ownControls.isEmpty() ? null : panelControlsBox, controlsBox);
    }

    /** Right-aligned window controls; hosts may insert their own, e.g. a link button. */
    public HBox getControlsBox() {
        return controlsBox;
    }

    /**
     * Returns the options dropdown menu. Widgets add their MenuItem/CheckMenuItem here.
     */
    public ContextMenu getOptionsMenu() {
        return optionsMenu;
    }

    /** @param onOptions fills the options menu; asked every time, because what a window offers depends on what it shows */
    public void setOnOptions(Runnable onOptions) {
        this.onOptions = onOptions;
    }

    /** What the options menu offers right now. */
    public java.util.List<javafx.scene.control.MenuItem> options() {
        if (onOptions != null) onOptions.run();
        return optionsMenu.getItems();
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
        if (titleLabel.lead() == null) titleLabel.nameProperty().set(newTitle);
        if (undockedStage != null) {
            undockedStage.setTitle(newTitle);
        }
    }

    /** What opens below the window's name while the mouse rests on it, see {@link demo.ui.fx.ui.WindowTitle#setCard}. */
    public void setTitleCard(java.util.function.Supplier<? extends Node> card) {
        titleLabel.setCard(card);
    }

    /** In a window that shows an instrument: what stands before its name in the bar, and that name. */
    public void setTitleLead(Node lead, String name) {
        titleLabel.setLead(lead);
        titleLabel.nameProperty().set(name);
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
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && !undocked) {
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
            if (e.getButton() == MouseButton.SECONDARY) {
                // During a drag the second button toggles the snap zones; it never resets or ends the drag.
                if (snapZones == null || maximized || undocked) return;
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
            if (e.getButton() != MouseButton.PRIMARY || e.getClickCount() >= 2) return;
            bringToFront();
            dragStartX = getLayoutX();
            dragStartY = getLayoutY();
            dragOffsetX = e.getScreenX();
            dragOffsetY = e.getScreenY();
            gripY = actionBar.sceneToLocal(e.getSceneX(), e.getSceneY()).getY();
            gesture.primaryPressed();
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
            if (result != SnapGesture.Result.IGNORED && dragDock != null && !undocked && dragDock.drop(e.getSceneX(), e.getSceneY())) {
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
            boolean overTarget = !overZone && dragDock != null && dragDock.hover(e.getSceneX(), e.getSceneY());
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
            setOpacity(overTarget ? 0.55 : 1);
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

            switch (resizeEdge) {
                case E:
                case NE:
                case SE:
                    newW = Math.max(MIN_WIDTH, resizeStartW + dx);
                    break;
                default: break;
            }
            switch (resizeEdge) {
                case W: case NW: case SW:
                    double dw = Math.min(dx, resizeStartW - MIN_WIDTH);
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
        dockedX = getLayoutX();
        dockedY = getLayoutY();
        dockedW = getWidth();
        dockedH = getHeight();

        dp.getChildren().remove(this);

        // Move action bar + content to floating stage
        getChildren().remove(actionBar);
        getChildren().remove(content);

        // Build custom title bar with window controls (same style as main window)
        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 12; -fx-padding: 0 8 0 4;");
        Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);

        Button winMin = new Button();
        winMin.setGraphic(createWinIcon("min"));
        winMin.getStyleClass().add("win-btn");
        winMin.setFocusTraversable(false);

        Button winMax = new Button();
        winMax.setGraphic(createWinIcon("max"));
        winMax.getStyleClass().add("win-btn");
        winMax.setFocusTraversable(false);

        Button winClose = new Button();
        winClose.setGraphic(createWinIcon("close"));
        winClose.getStyleClass().addAll("win-btn", "win-close");
        winClose.setFocusTraversable(false);

        HBox winControls = new HBox(winMin, winMax, winClose);
        winControls.setAlignment(Pos.CENTER);

        HBox topBar = new HBox(4, actionBar, titleSpacer, winControls);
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
        Scene scene = new Scene(root, dockedW, dockedH);
        if (dp.getScene() != null) scene.getStylesheets().addAll(dp.getScene().getStylesheets());
        undockedStage.setScene(scene);
        undockedStage.setTitle(title);
        undockedStage.setOnCloseRequest(e -> {
            e.consume();
            redock();
        });

        // Window controls actions
        winMin.setOnAction(e -> undockedStage.setIconified(true));
        final double[] restoreState = new double[5]; // x, y, w, h, maximized
        winMax.setOnAction(e -> {
            if (restoreState[4] == 1) {
                undockedStage.setX(restoreState[0]);
                undockedStage.setY(restoreState[1]);
                undockedStage.setWidth(restoreState[2]);
                undockedStage.setHeight(restoreState[3]);
                winMax.setGraphic(createWinIcon("max"));
                restoreState[4] = 0;
            } else {
                restoreState[0] = undockedStage.getX();
                restoreState[1] = undockedStage.getY();
                restoreState[2] = undockedStage.getWidth();
                restoreState[3] = undockedStage.getHeight();
                var bounds = javafx.stage.Screen.getPrimary().getVisualBounds();
                undockedStage.setX(bounds.getMinX());
                undockedStage.setY(bounds.getMinY());
                undockedStage.setWidth(bounds.getWidth());
                undockedStage.setHeight(bounds.getHeight());
                winMax.setGraphic(createWinIcon("restore"));
                restoreState[4] = 1;
            }
        });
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
                javafx.application.Platform.runLater(() -> NativeWindows.beginMove(undockedStage));
                return;
            }
            undockedStage.setX(e.getScreenX() - dragOff[0]);
            undockedStage.setY(e.getScreenY() - dragOff[1]);
        });
        topBar.setOnMouseReleased(e -> nativeDrag[0] = false);
        topBar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && isOnBar(e)) redock();
        });

        undocked = true;
        updateDockIcon();
        closeLabel.setVisible(false);
        closeLabel.setManaged(false);
        minimizeLabel.setVisible(false);
        minimizeLabel.setManaged(false);
        undockedStage.show();
        NativeWindows.attach(undockedStage);
        undockedStage.focusedProperty().addListener((observable, oldValue, value) -> {
            if (onWindowFocusChanged != null) onWindowFocusChanged.run();
        });
        if (onDockingChanged != null) onDockingChanged.accept(true);
    }

    private static boolean isOnBar(MouseEvent e) {
        Object target = e.getTarget();
        if (target instanceof javafx.scene.Node node) {
            while (node != null) {
                if (node instanceof Button || node instanceof javafx.scene.control.TextField) return false;
                node = node.getParent();
            }
        }
        return true;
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

        dockedParent.getChildren().add(this);
        bringToFront();

        undockedStage.close();
        undockedStage = null;
        undocked = false;
        updateDockIcon();
        closeLabel.setVisible(true);
        closeLabel.setManaged(true);
        minimizeLabel.setVisible(onMinimize != null);
        minimizeLabel.setManaged(onMinimize != null);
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
