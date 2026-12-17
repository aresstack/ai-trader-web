package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import demo.ui.fx.header.FxClockLabel;
import demo.ui.fx.header.FxStatusBar;
import demo.ui.fx.header.FxStatusBarRegistry;
import demo.ui.fx.menu.FxHamburgerMenu;
import demo.ui.fx.search.FxSearchBar;
import demo.ui.fx.shell.WorkspaceShell;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.WorkspaceLibrary;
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
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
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

import java.util.function.Consumer;

/**
 * Undecorated main window: custom title bar with global search, workspace switcher and sidebar
 * toggles, the workspace shell in the centre and the account status bar at the bottom.
 */
public class MainWindow {
    private static final double RESIZE_MARGIN = 6;
    private static final double ICON_SIZE = 10;

    private final DesktopContext context;
    private final WorkspaceShell shell;
    private final WorkspaceLibrary library;
    private final Runnable openSettings;
    private final Consumer<String> onQuery;
    private FxErrorHandler errorHandler;
    private FxStatusBar statusBar;
    private double dragOffsetX, dragOffsetY;
    private double resizeStartX, resizeStartY, resizeStartW, resizeStartH, resizeStartStageX, resizeStartStageY;
    private String resizeEdge = "";
    private double restoreX, restoreY, restoreW, restoreH;
    private boolean maximized;

    public MainWindow(DesktopContext context, WorkspaceShell shell, WorkspaceLibrary library,
                      Runnable openSettings, Consumer<String> onQuery) {
        this.context = context;
        this.shell = shell;
        this.library = library;
        this.openSettings = openSettings;
        this.onQuery = onQuery;
    }

    public FxErrorHandler errorHandler() {
        return errorHandler;
    }

    public void show(Stage stage) {
        stage.initStyle(StageStyle.UNDECORATED);
        errorHandler = new FxErrorHandler(stage);
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> errorHandler.handle(throwable));
        BorderPane root = new BorderPane();
        // Fit the undecorated window into the visible screen area regardless of DPI scaling.
        Rectangle2D visual = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(root, Math.min(1400, visual.getWidth() * 0.92), Math.min(860, visual.getHeight() * 0.92));
        root.setTop(createTitleBar(stage, scene));
        statusBar = new FxStatusBar(context.connection(), context.accountOverview());
        FxStatusBarRegistry.register(statusBar);
        context.workspace().setOnFailure(statusBar::showMessage);
        root.setBottom(statusBar);
        root.setCenter(shell);
        installEdgeResize(root, stage);
        Theme.current().apply(scene);
        installGlobalShortcuts(scene);
        stage.setTitle("AiTrader");
        stage.setScene(scene);
        stage.setX(visual.getMinX() + (visual.getWidth() - scene.getWidth()) / 2);
        stage.setY(visual.getMinY() + (visual.getHeight() - scene.getHeight()) / 2);
        stage.show();
        stage.setOnCloseRequest(event -> shell.closeAll());
    }

    private HBox createTitleBar(Stage stage, Scene scene) {
        Button hamburger = new Button("☰");
        hamburger.setFocusTraversable(false);
        ContextMenu menu = FxHamburgerMenu.build(scene, context.workspace(), library, shell::capture,
                context.connection(), openSettings);
        hamburger.setOnAction(event -> menu.show(hamburger, Side.BOTTOM, 0, 0));
        Label title = new Label("AiTrader");
        title.getStyleClass().add("app-title");
        FxSearchBar search = new FxSearchBar("Instrument suchen …", "search-bar");
        search.setPrefWidth(240);
        search.getTextField().setId("global-search");
        search.setOnSearch(onQuery::accept);
        HBox workspaces = workspaceSwitcher();
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox sidebars = sidebarToggles();
        FxClockLabel clock = new FxClockLabel();
        Button minimize = windowButton(createMinimizeIcon(), "win-btn");
        minimize.setOnAction(event -> stage.setIconified(true));
        Button maximize = windowButton(createMaximizeIcon(false), "win-btn");
        maximize.setOnAction(event -> toggleMaximize(stage, maximize));
        Button close = windowButton(createCloseIcon(), "win-btn", "win-close");
        close.setOnAction(event -> {
            shell.closeAll();
            stage.close();
        });
        HBox bar = new HBox(6, hamburger, title, search, workspaces, spacer, sidebars, clock,
                new HBox(minimize, maximize, close));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(3, 4, 3, 4));
        bar.getStyleClass().add("title-bar");
        installDrag(bar, stage, maximize);
        return bar;
    }

    /** One toggle per saved workspace; the selection mirrors the workspace state. */
    private HBox workspaceSwitcher() {
        HBox box = new HBox(2);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(0, 0, 0, 12));
        ToggleGroup group = new ToggleGroup();
        Runnable rebuild = () -> {
            box.getChildren().clear();
            for (WorkspaceConfiguration configuration : library.configurations()) {
                ToggleButton button = new ToggleButton(configuration.name());
                button.setFocusTraversable(false);
                button.setToggleGroup(group);
                button.setUserData(configuration.id());
                button.setSelected(configuration.id().equals(context.workspace().state().workspaceId()));
                button.setOnAction(event -> {
                    if (configuration.id().equals(context.workspace().state().workspaceId())) button.setSelected(true);
                    else library.switchTo(configuration.id());
                });
                box.getChildren().add(button);
            }
        };
        rebuild.run();
        library.configurations().addListener((javafx.collections.ListChangeListener<WorkspaceConfiguration>) change -> rebuild.run());
        context.workspace().stateProperty().addListener((observable, oldValue, state) -> {
            for (Node node : box.getChildren()) {
                ((ToggleButton) node).setSelected(state.workspaceId().equals(node.getUserData()));
            }
        });
        return box;
    }

    private HBox sidebarToggles() {
        ToggleButton explorer = sidebarToggle("☰ Explorer", "Market Explorer (Strg+B)");
        ToggleButton order = sidebarToggle("Order", "Orderticket (Strg+O)");
        ToggleButton assistant = sidebarToggle("KI", "KI-Assistent (Strg+J)");
        explorer.setOnAction(event -> context.workspace().execute(new WorkspaceCommand.ShowExplorer(explorer.isSelected())));
        order.setOnAction(event -> context.workspace().execute(new WorkspaceCommand.ShowOrderPanel(order.isSelected())));
        assistant.setOnAction(event -> context.workspace().execute(new WorkspaceCommand.ShowAssistant(assistant.isSelected())));
        Runnable sync = () -> {
            var state = context.workspace().state();
            explorer.setSelected(state.explorerVisible());
            order.setSelected(state.orderPanelVisible());
            assistant.setSelected(state.assistantVisible());
        };
        sync.run();
        context.workspace().stateProperty().addListener((observable, oldValue, state) -> sync.run());
        HBox box = new HBox(2, explorer, order, assistant);
        box.setAlignment(Pos.CENTER);
        return box;
    }

    private static ToggleButton sidebarToggle(String text, String tooltip) {
        ToggleButton button = new ToggleButton(text);
        button.setFocusTraversable(false);
        button.setTooltip(new Tooltip(tooltip));
        return button;
    }

    private static Button windowButton(Node icon, String... styles) {
        Button button = new Button();
        button.setGraphic(icon);
        button.getStyleClass().addAll(styles);
        button.setFocusTraversable(false);
        return button;
    }

    private void installDrag(HBox bar, Stage stage, Button maximize) {
        bar.setOnMousePressed(e -> {
            if (isOnBar(e)) {
                dragOffsetX = e.getScreenX() - stage.getX();
                dragOffsetY = e.getScreenY() - stage.getY();
            }
        });
        bar.setOnMouseDragged(e -> {
            if (!isOnBar(e)) return;
            if (maximized) {
                double relX = dragOffsetX / stage.getWidth();
                toggleMaximize(stage, maximize);
                dragOffsetX = relX * stage.getWidth();
                dragOffsetY = e.getScreenY() - stage.getY();
            }
            stage.setX(e.getScreenX() - dragOffsetX);
            stage.setY(e.getScreenY() - dragOffsetY);
        });
        bar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && isOnBar(e)) toggleMaximize(stage, maximize);
        });
    }

    private boolean isOnBar(MouseEvent e) {
        Object target = e.getTarget();
        if (target instanceof Node node) {
            while (node != null) {
                if (node instanceof javafx.scene.control.ButtonBase || node instanceof javafx.scene.control.TextField) return false;
                node = node.getParent();
            }
        }
        return true;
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

    private static Node createMinimizeIcon() {
        Canvas c = new Canvas(ICON_SIZE, ICON_SIZE);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.setStroke(Color.gray(0.45));
        gc.setLineWidth(1.2);
        gc.strokeLine(1, ICON_SIZE / 2, ICON_SIZE - 1, ICON_SIZE / 2);
        return c;
    }

    private static Node createMaximizeIcon(boolean restored) {
        Canvas c = new Canvas(ICON_SIZE, ICON_SIZE);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.setStroke(Color.gray(0.45));
        gc.setLineWidth(1.2);
        if (!restored) {
            gc.strokeRect(1, 1, ICON_SIZE - 2, ICON_SIZE - 2);
        } else {
            double off = 2.5;
            gc.strokeRect(off, 0.5, ICON_SIZE - off - 1, ICON_SIZE - off - 1);
            gc.strokeRect(0.5, off, ICON_SIZE - off - 1, ICON_SIZE - off - 1);
        }
        return c;
    }

    private static Node createCloseIcon() {
        Canvas c = new Canvas(ICON_SIZE, ICON_SIZE);
        GraphicsContext gc = c.getGraphicsContext2D();
        gc.setStroke(Color.gray(0.45));
        gc.setLineWidth(1.3);
        gc.strokeLine(1, 1, ICON_SIZE - 1, ICON_SIZE - 1);
        gc.strokeLine(ICON_SIZE - 1, 1, 1, ICON_SIZE - 1);
        return c;
    }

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
            double minW = 700, minH = 450;
            if (resizeEdge.contains("E")) stage.setWidth(Math.max(minW, resizeStartW + dx));
            if (resizeEdge.contains("S")) stage.setHeight(Math.max(minH, resizeStartH + dy));
            if (resizeEdge.contains("W")) {
                double newW = Math.max(minW, resizeStartW - dx);
                if (newW > minW) stage.setX(resizeStartStageX + dx);
                stage.setWidth(newW);
            }
            if (resizeEdge.contains("N")) {
                double newH = Math.max(minH, resizeStartH - dy);
                if (newH > minH) stage.setY(resizeStartStageY + dy);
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

    private void installGlobalShortcuts(Scene scene) {
        var workspace = context.workspace();
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F, KeyCombination.CONTROL_DOWN),
                () -> onQuery.accept(""));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.B, KeyCombination.CONTROL_DOWN),
                () -> workspace.execute(new WorkspaceCommand.ShowExplorer(!workspace.state().explorerVisible())));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.J, KeyCombination.CONTROL_DOWN),
                () -> workspace.execute(new WorkspaceCommand.ShowAssistant(!workspace.state().assistantVisible())));
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.O, KeyCombination.CONTROL_DOWN),
                () -> workspace.execute(new WorkspaceCommand.ShowOrderPanel(!workspace.state().orderPanelVisible())));
        KeyCode[] digits = {KeyCode.DIGIT1, KeyCode.DIGIT2, KeyCode.DIGIT3, KeyCode.DIGIT4, KeyCode.DIGIT5};
        for (int i = 0; i < digits.length; i++) {
            int index = i;
            scene.getAccelerators().put(new KeyCodeCombination(digits[i], KeyCombination.CONTROL_DOWN), () -> {
                if (index < library.configurations().size()) library.switchTo(library.configurations().get(index).id());
            });
        }
    }
}
