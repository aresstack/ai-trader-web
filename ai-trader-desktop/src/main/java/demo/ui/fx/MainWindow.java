package demo.ui.fx;






import demo.ui.fx.header.FxClockLabel;
import demo.ui.fx.header.FxStatusBar;
import demo.ui.fx.header.FxStatusBarRegistry;
import demo.ui.fx.menu.FxHamburgerMenu;
import demo.ui.fx.search.FxSearchBar;
import demo.ui.fx.window.DockPane;
import demo.ui.fx.window.WindowManager;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.geometry.Side;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * JavaFX main window with custom undecorated title bar that integrates
 * hamburger menu, instrument search, view buttons, clock, and window controls.
 */

public class MainWindow {

    private final WindowManager windowManager;
    private final demo.ui.fx.connection.ConnectionController connection;
    private final demo.ui.fx.account.AccountOverviewController accountOverview;
    private final Runnable openSettings;

    private volatile FxErrorHandler errorHandler;

    // For window dragging
    private double dragOffsetX, dragOffsetY;

    // For edge resize
    private static final double RESIZE_MARGIN = 6;
    private double resizeStartX, resizeStartY;
    private double resizeStartW, resizeStartH;
    private double resizeStartStageX, resizeStartStageY;
    private String resizeEdge = "";

    // For maximize toggle
    private double restoreX, restoreY, restoreW, restoreH;
    private boolean maximized = false;

    public MainWindow(WindowManager windowManager, demo.ui.fx.connection.ConnectionController connection,
                      demo.ui.fx.account.AccountOverviewController accountOverview, Runnable openSettings) {
        this.windowManager = windowManager;
        this.connection = connection;
        this.accountOverview = accountOverview;
        this.openSettings = openSettings;

    }

    public void show(Stage stage) {
        stage.initStyle(StageStyle.UNDECORATED);

        FxErrorHandler errorHandler = new FxErrorHandler(stage);
        this.errorHandler = errorHandler;
        windowManager.setErrorHandler(errorHandler);

        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> errorHandler.handle(throwable));

        BorderPane root = new BorderPane();

        // Custom title bar
        HBox titleBar = createTitleBar(stage);
        root.setTop(titleBar);

        // Status bar
        FxStatusBar statusBar = new FxStatusBar(connection, accountOverview);
        FxStatusBarRegistry.register(statusBar);
        root.setBottom(statusBar);

        // Dock pane
        DockPane dockPane = new DockPane();
        windowManager.setDockPane(dockPane);
        root.setCenter(dockPane);

        // Edge resize on the root
        installEdgeResize(root, stage);

        Scene scene = new Scene(root, 1200, 800);
        scene.getStylesheets().add(getClass().getResource("aitrader.css").toExternalForm());
        installGlobalShortcuts(scene, stage);

        stage.setTitle("AiTrader Web");
        stage.setScene(scene);
        stage.show();

        stage.setOnCloseRequest(e -> windowManager.closeAll());
    }

    private HBox createTitleBar(Stage stage) {
        // --- Hamburger ---
        Button hamburger = new Button("☰");
        hamburger.setFocusTraversable(false);
        ContextMenu fxMenu = FxHamburgerMenu.build(stage, windowManager, connection, openSettings);
        hamburger.setOnAction(e -> fxMenu.show(hamburger, Side.BOTTOM, 0, 0));

        // --- App title ---
        Label title = new Label("AiTrader");
        title.setStyle("-fx-font-weight: bold; -fx-font-size: 13; -fx-padding: 0 8 0 4;");

        // --- Search (blue rounded bar like MainframeMate) ---
        FxSearchBar search = new FxSearchBar("Überall suchen…", "search-bar");
        search.setPrefWidth(220);
        search.setOnSearch(q -> windowManager.openSearch(q));

        // --- View buttons ---
        Button depot = viewBtn(ViewId.DEPOT);
        Button watchlist = viewBtn(ViewId.WATCHLIST);
        Button chart = viewBtn(ViewId.CHART);
        Button order = viewBtn(ViewId.ORDER);
        Button orderbook = viewBtn(ViewId.ORDERBOOK);
        Button news = viewBtn(ViewId.NEWS);

        // --- Clock ---
        FxClockLabel clock = new FxClockLabel();
        clock.setOnOpenWidget(() -> windowManager.openOrFocus(ViewId.CLOCK));

        // --- Spacer ---
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // --- Window controls (drawn via styled Region to guarantee equal sizing) ---
        Button minimize = new Button();
        minimize.setGraphic(createMinimizeIcon());
        minimize.getStyleClass().add("win-btn");
        minimize.setFocusTraversable(false);
        minimize.setOnAction(e -> stage.setIconified(true));

        Button maximize = new Button();
        maximize.setGraphic(createMaximizeIcon(false));
        maximize.getStyleClass().add("win-btn");
        maximize.setFocusTraversable(false);
        maximize.setOnAction(e -> toggleMaximize(stage, maximize));

        Button close = new Button();
        close.setGraphic(createCloseIcon());
        close.getStyleClass().addAll("win-btn", "win-close");
        close.setFocusTraversable(false);
        close.setOnAction(e -> {
            windowManager.closeAll();
            stage.close();
        });

        HBox winControls = new HBox(minimize, maximize, close);
        winControls.setAlignment(Pos.CENTER);

        // --- Assemble ---
        HBox bar = new HBox(6,
                hamburger, title, search,
                depot, watchlist, chart, order, orderbook, news,
                spacer, clock, winControls);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(3, 4, 3, 4));
        bar.getStyleClass().add("title-bar");

        // Drag to move (only on non-interactive areas)
        bar.setOnMousePressed(e -> {
            if (isOnBar(e)) {
                dragOffsetX = e.getScreenX() - stage.getX();
                dragOffsetY = e.getScreenY() - stage.getY();
            }
        });
        bar.setOnMouseDragged(e -> {
            if (isOnBar(e)) {
                if (maximized) {
                    // Restore from maximized while dragging
                    double relX = dragOffsetX / stage.getWidth();
                    toggleMaximize(stage, maximize);
                    dragOffsetX = relX * stage.getWidth();
                    dragOffsetY = e.getScreenY() - stage.getY();
                }
                stage.setX(e.getScreenX() - dragOffsetX);
                stage.setY(e.getScreenY() - dragOffsetY);
            }
        });
        bar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && isOnBar(e)) {
                toggleMaximize(stage, maximize);
            }
        });

        return bar;
    }

    /**
     * Returns true if the mouse event target is the bar itself (not a button/textfield).
     */
    private boolean isOnBar(MouseEvent e) {
        Object target = e.getTarget();
        if (target instanceof javafx.scene.Node node) {
            // Walk up to find if we hit an interactive control
            while (node != null) {
                if (node instanceof Button || node instanceof javafx.scene.control.TextField) return false;
                node = node.getParent();
            }
        }
        return true;
    }

    private Button viewBtn(ViewId viewId) {
        Button btn = new Button(viewId.getDisplayName());
        btn.setFocusTraversable(false);
        btn.setOnAction(e -> windowManager.openOrFocus(viewId));
        return btn;
    }

    private void toggleMaximize(Stage stage, Button maximizeBtn) {
        if (maximized) {
            stage.setX(restoreX);
            stage.setY(restoreY);
            stage.setWidth(restoreW);
            stage.setHeight(restoreH);
            maximizeBtn.setGraphic(createMaximizeIcon(false));
            maximized = false;
        } else {
            restoreX = stage.getX();
            restoreY = stage.getY();
            restoreW = stage.getWidth();
            restoreH = stage.getHeight();
            Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            stage.setX(bounds.getMinX());
            stage.setY(bounds.getMinY());
            stage.setWidth(bounds.getWidth());
            stage.setHeight(bounds.getHeight());
            maximizeBtn.setGraphic(createMaximizeIcon(true));
            maximized = true;
        }
    }

    // ---- Window control icons (Canvas-drawn, guaranteed equal size) ----
    private static final double ICON_SIZE = 10;

    private static Node createMinimizeIcon() {
        Canvas c = new Canvas(ICON_SIZE, ICON_SIZE);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.setStroke(Color.gray(0.2));
        gc.setLineWidth(1.2);
        gc.strokeLine(1, ICON_SIZE / 2, ICON_SIZE - 1, ICON_SIZE / 2);
        return c;
    }

    private static Node createMaximizeIcon(boolean restored) {
        Canvas c = new Canvas(ICON_SIZE, ICON_SIZE);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.setStroke(Color.gray(0.2));
        gc.setLineWidth(1.2);
        if (!restored) {
            // Single rectangle
            gc.strokeRect(1, 1, ICON_SIZE - 2, ICON_SIZE - 2);
        } else {
            // Two overlapping rectangles (restore icon)
            double off = 2.5;
            gc.strokeRect(off, 0.5, ICON_SIZE - off - 1, ICON_SIZE - off - 1);
            gc.strokeRect(0.5, off, ICON_SIZE - off - 1, ICON_SIZE - off - 1);
        }
        return c;
    }

    private static Node createCloseIcon() {
        Canvas c = new Canvas(ICON_SIZE, ICON_SIZE);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.setStroke(Color.gray(0.2));
        gc.setLineWidth(1.3);
        gc.strokeLine(1, 1, ICON_SIZE - 1, ICON_SIZE - 1);
        gc.strokeLine(ICON_SIZE - 1, 1, 1, ICON_SIZE - 1);
        return c;
    }

    // ---- Edge resize ----
    private void installEdgeResize(Region root, Stage stage) {
        root.setOnMouseMoved(e -> {
            String edge = detectEdge(e, root);
            root.setCursor(switch (edge) {
                case "N", "S" -> Cursor.N_RESIZE;
                case "E", "W" -> Cursor.E_RESIZE;
                case "NE", "SW" -> Cursor.NE_RESIZE;
                case "NW", "SE" -> Cursor.NW_RESIZE;
                default -> Cursor.DEFAULT;
            });
        });
        root.setOnMousePressed(e -> {
            resizeEdge = detectEdge(e, root);
            if (!resizeEdge.isEmpty()) {
                resizeStartX = e.getScreenX();
                resizeStartY = e.getScreenY();
                resizeStartW = stage.getWidth();
                resizeStartH = stage.getHeight();
                resizeStartStageX = stage.getX();
                resizeStartStageY = stage.getY();
            }
        });
        root.setOnMouseDragged(e -> {
            if (resizeEdge.isEmpty()) return;
            double dx = e.getScreenX() - resizeStartX;
            double dy = e.getScreenY() - resizeStartY;
            double minW = 600, minH = 400;

            if (resizeEdge.contains("E")) {
                stage.setWidth(Math.max(minW, resizeStartW + dx));
            }
            if (resizeEdge.contains("S")) {
                stage.setHeight(Math.max(minH, resizeStartH + dy));
            }
            if (resizeEdge.contains("W")) {
                double newW = Math.max(minW, resizeStartW - dx);
                if (newW > minW) {
                    stage.setX(resizeStartStageX + dx);
                }
                stage.setWidth(newW);
            }
            if (resizeEdge.contains("N")) {
                double newH = Math.max(minH, resizeStartH - dy);
                if (newH > minH) {
                    stage.setY(resizeStartStageY + dy);
                }
                stage.setHeight(newH);
            }
        });
        root.setOnMouseReleased(e -> resizeEdge = "");
    }

    private String detectEdge(MouseEvent e, Region root) {
        double x = e.getX(), y = e.getY();
        double w = root.getWidth(), h = root.getHeight();
        StringBuilder sb = new StringBuilder();
        if (y < RESIZE_MARGIN) sb.append("N");
        if (y > h - RESIZE_MARGIN) sb.append("S");
        if (x < RESIZE_MARGIN) sb.append("W");
        if (x > w - RESIZE_MARGIN) sb.append("E");
        return sb.toString();
    }

    private void installGlobalShortcuts(Scene scene, Stage stage) {
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openSearch(""));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.W, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openOrFocus(ViewId.WATCHLIST));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.O, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openOrFocus(ViewId.ORDER));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.B, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openOrFocus(ViewId.ORDERBOOK));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.D, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openOrFocus(ViewId.DEPOT));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.N, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openOrFocus(ViewId.NEWS));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.G, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openOrFocus(ViewId.CHART));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.Y, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openOrFocus(ViewId.TIMESALES));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.L, KeyCombination.CONTROL_DOWN),
                () -> windowManager.openOrFocus(ViewId.LEVEL2));
    }
}
