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

    private static final double BAR_HEIGHT = 28;
    private static final double STATUS_HEIGHT = 20;
    private static final double RESIZE_MARGIN = 8;
    private static final double SNAP_DISTANCE = 15;
    private static final double MIN_WIDTH = 180;
    private static final double MIN_HEIGHT = 120;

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

    private final Label titleLabel;
    private final Label statusTextLabel;
    private final HBox statusBar;

    private final Label dockUndockLabel;
    private final Label closeLabel;
    private final Label refreshLabel;
    private final ContextMenu optionsMenu;
    private final Label optionsLabel;

    private Runnable onClose;
    private Runnable onRefresh;

    // undock state
    private boolean undocked = false;
    private Stage undockedStage;
    private DockPane dockedParent;
    private double dockedX, dockedY, dockedW, dockedH;

    // drag state
    private double dragStartX, dragStartY;
    private double dragOffsetX, dragOffsetY;

    // resize state
    private enum ResizeEdge {NONE, N, S, E, W, NE, NW, SE, SW }
    private ResizeEdge resizeEdge = ResizeEdge.NONE;
    private double resizeStartX, resizeStartY;
    private double resizeStartLayoutX, resizeStartLayoutY;
    private double resizeStartW, resizeStartH;

    public DockWidget(String title, Node content) {
        this.title = title;
        this.content = content;

        // ── Action bar ───────────────────────────────────────────
        // Title label (left)
        titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 11; -fx-padding: 0 6 0 2;");
        titleLabel.setMinWidth(Region.USE_PREF_SIZE);

        // Left: widget actions
        actionsBox = new HBox(6);
        actionsBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(actionsBox, Priority.ALWAYS);

        // Right: refresh + dock/undock + close
        refreshLabel = new Label("\u21BB"); // ↻
        refreshLabel.setTooltip(new Tooltip("Aktualisieren"));
        refreshLabel.setStyle("-fx-font-size: 14px; -fx-cursor: hand; -fx-padding: 0 4 0 4;");
        refreshLabel.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && onRefresh != null) {
                onRefresh.run();
                e.consume();
            }
        });

        dockUndockLabel = new Label("\u2197"); // ↗ abdocken
        dockUndockLabel.setTooltip(new Tooltip("Abdocken"));
        dockUndockLabel.setStyle("-fx-font-size: 14px; -fx-cursor: hand; -fx-padding: 0 4 0 4;");
        dockUndockLabel.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                if (undocked) redock();
                else undock();
                e.consume();
            }
        });

        closeLabel = new Label("\u2715"); // ✕
        closeLabel.setTooltip(new Tooltip("Schlie\u00dfen"));
        closeLabel.setStyle("-fx-font-size: 12px; -fx-cursor: hand; -fx-padding: 0 4 0 4;");
        closeLabel.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                if (undocked) {
                    redock();
                }
                if (onClose != null) onClose.run();
                e.consume();
            }
        });

        // Options dropdown – single ▼, click opens ContextMenu
        optionsMenu = new ContextMenu();
        optionsLabel = new Label("\u25BC"); // ▼
        optionsLabel.setTooltip(new Tooltip("Optionen"));
        optionsLabel.setStyle("-fx-font-size: 12px; -fx-cursor: hand; -fx-padding: 0 4 0 4;");
        optionsLabel.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                optionsMenu.show(optionsLabel, Side.BOTTOM, 0, 0);
                e.consume();
            }
        });

        HBox controlsBox = new HBox(4, optionsLabel, refreshLabel, dockUndockLabel, closeLabel);
        controlsBox.setAlignment(Pos.CENTER_RIGHT);

        actionBar = new HBox(4, titleLabel, actionsBox, controlsBox);
        actionBar.setPadding(new Insets(2, 6, 2, 6));
        actionBar.setAlignment(Pos.CENTER_LEFT);
        actionBar.setStyle("-fx-background-color: linear-gradient(to bottom, #e8e8e8, #d0d0d0); "
                + "-fx-border-color: #bbb; -fx-border-width: 0 0 1 0;");
        actionBar.setPrefHeight(BAR_HEIGHT);
        actionBar.setMinHeight(BAR_HEIGHT);
        actionBar.setMaxHeight(BAR_HEIGHT);

        // ── Status bar ───────────────────────────────────────────
        statusTextLabel = new Label();
        statusTextLabel.setStyle("-fx-font-size: 11; -fx-text-fill: #555; -fx-padding: 1 6 1 6;");
        statusBar = new HBox(statusTextLabel);
        statusBar.setStyle("-fx-background-color: #f0f0f0; -fx-border-color: #ccc; -fx-border-width: 1 0 0 0;");
        statusBar.setPrefHeight(STATUS_HEIGHT);
        statusBar.setMinHeight(STATUS_HEIGHT);
        statusBar.setMaxHeight(STATUS_HEIGHT);
        statusBar.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(actionBar, content, statusBar);

        setStyle("-fx-background-color: white; -fx-border-color: #999; -fx-border-width: 1; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.25), 6, 0, 2, 2);");

        setManaged(false);

        setupDrag();
        setupResize();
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
     * Returns the options dropdown menu. Widgets add their MenuItem/CheckMenuItem here.
     */
    public ContextMenu getOptionsMenu() {
        return optionsMenu;
    }

    public void setOnClose(Runnable onClose) {
        this.onClose = onClose;
    }

    public void setOnRefresh(Runnable onRefresh) {
        this.onRefresh = onRefresh;
    }

    public void setTitle(String newTitle) {
        this.title = newTitle;
        titleLabel.setText(newTitle);
        if (undockedStage != null) {
            undockedStage.setTitle(newTitle);
        }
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
        if (undocked) {
            dockUndockLabel.setText("\u2199"); // ↙
            dockUndockLabel.getTooltip().setText("Eindocken");
        } else {
            dockUndockLabel.setText("\u2197"); // ↗
            dockUndockLabel.getTooltip().setText("Abdocken");
        }
    }

    // ── Drag (action bar) ────────────────────────────────────────

    private void setupDrag() {
        actionBar.setCursor(Cursor.MOVE);

        actionBar.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                if (undocked) redock(); else undock();
                e.consume();
            }
        });

        actionBar.setOnMousePressed(e -> {
            if (e.getClickCount() >= 2) return;
            bringToFront();
            dragStartX = getLayoutX();
            dragStartY = getLayoutY();
            dragOffsetX = e.getScreenX();
            dragOffsetY = e.getScreenY();
            e.consume();
        });

        actionBar.setOnMouseDragged(e -> {
            double dx = e.getScreenX() - dragOffsetX;
            double dy = e.getScreenY() - dragOffsetY;
            double newX = snapX(dragStartX + dx, getWidth());
            double newY = snapY(dragStartY + dy, getHeight());
            setLayoutX(newX);
            setLayoutY(newY);
            e.consume();
        });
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
            if (resizeEdge != ResizeEdge.NONE) e.consume();
        });
    }

    private void updateResizeCursor(MouseEvent e) {
        ResizeEdge edge = detectEdge(e.getX(), e.getY());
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

        BorderPane root = new BorderPane();
        root.setTop(topBar);
        root.setCenter(content);

        undockedStage = new Stage();
        undockedStage.initStyle(StageStyle.UNDECORATED);
        Scene scene = new Scene(root, dockedW, dockedH);
        String css = getClass().getResource("/demo/ui/fx/aitrader.css") != null
                ? getClass().getResource("/demo/ui/fx/aitrader.css").toExternalForm() : null;
        if (css != null) scene.getStylesheets().add(css);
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

        // Drag to move via title bar area
        final double[] dragOff = new double[2];
        topBar.setOnMousePressed(e -> {
            if (isOnBar(e)) {
                dragOff[0] = e.getScreenX() - undockedStage.getX();
                dragOff[1] = e.getScreenY() - undockedStage.getY();
            }
        });
        topBar.setOnMouseDragged(e -> {
            if (isOnBar(e)) {
                undockedStage.setX(e.getScreenX() - dragOff[0]);
                undockedStage.setY(e.getScreenY() - dragOff[1]);
            }
        });
        topBar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && isOnBar(e)) redock();
        });

        undocked = true;
        updateDockIcon();
        closeLabel.setVisible(false);
        closeLabel.setManaged(false);
        undockedStage.show();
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

    private static Canvas createWinIcon(String type) {
        Canvas c = new Canvas(WIN_ICON_SIZE, WIN_ICON_SIZE);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.setStroke(Color.gray(0.2));
        gc.setLineWidth(1.2);
        switch (type) {
            case "min" -> gc.strokeLine(1, WIN_ICON_SIZE / 2, WIN_ICON_SIZE - 1, WIN_ICON_SIZE / 2);
            case "max" -> gc.strokeRect(1, 1, WIN_ICON_SIZE - 2, WIN_ICON_SIZE - 2);
            case "restore" -> {
                double off = 2.5;
                gc.strokeRect(off, 0.5, WIN_ICON_SIZE - off - 1, WIN_ICON_SIZE - off - 1);
                gc.strokeRect(0.5, off, WIN_ICON_SIZE - off - 1, WIN_ICON_SIZE - off - 1);
            }
            case "close" -> {
                gc.setLineWidth(1.3);
                gc.strokeLine(1, 1, WIN_ICON_SIZE - 1, WIN_ICON_SIZE - 1);
                gc.strokeLine(WIN_ICON_SIZE - 1, 1, 1, WIN_ICON_SIZE - 1);
            }
        }
        return c;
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
