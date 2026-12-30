package demo.ui.fx;

import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.header.FxStatusBar;
import demo.ui.fx.header.FxStatusBarRegistry;
import demo.ui.fx.menu.FxHamburgerMenu;
import demo.ui.fx.shell.GlobalSearch;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.shell.PerspectiveTabs;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.window.WindowPlacement;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.geometry.Side;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * Undecorated main window: compact title bar (menu, name, global search, perspective tabs,
 * window controls), the perspective host in the centre and the account status bar below.
 */
public class MainWindow {
    private static final double RESIZE_MARGIN = 6;

    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final PerspectiveHost host;
    private final Runnable openSettings;
    private final FxShortcuts shortcuts;
    private FxErrorHandler errorHandler;
    private FxStatusBar statusBar;
    private GlobalSearch search;
    private double dragOffsetX, dragOffsetY;
    private double resizeStartX, resizeStartY, resizeStartW, resizeStartH, resizeStartStageX, resizeStartStageY;
    private String resizeEdge = "";
    private double restoreX, restoreY, restoreW, restoreH;
    private boolean maximized;
    private demo.ui.fx.workspace.JsonWindowPlacementStore placements;

    public MainWindow(DesktopContext context, FxPerspectives perspectives, PerspectiveHost host, Runnable openSettings) {
        this(context, perspectives, host, openSettings, FxShortcuts.transientDefaults());
    }

    public MainWindow(DesktopContext context, FxPerspectives perspectives, PerspectiveHost host, Runnable openSettings,
                      Shortcuts shortcuts) {
        this.context = context;
        this.perspectives = perspectives;
        this.host = host;
        this.openSettings = openSettings;
        this.shortcuts = new FxShortcuts(shortcuts);
    }

    /** Start where the window was last time and keep that file up to date. */
    public MainWindow rememberPlacement(java.nio.file.Path file) {
        placements = file == null ? null : new demo.ui.fx.workspace.JsonWindowPlacementStore(file);
        return this;
    }

    public FxShortcuts shortcuts() {
        return shortcuts;
    }

    public FxErrorHandler errorHandler() {
        return errorHandler;
    }

    public void show(Stage stage) {
        stage.initStyle(StageStyle.UNDECORATED);
        errorHandler = new FxErrorHandler(stage);
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> errorHandler.handle(throwable));
        BorderPane root = new BorderPane();
        Rectangle2D visual = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(root, Math.min(1500, visual.getWidth() * 0.92), Math.min(900, visual.getHeight() * 0.92));
        root.setTop(createTitleBar(stage, scene));
        statusBar = new FxStatusBar(context.connection(), context.accountOverview(),
                new demo.ui.fx.account.PositionValuationModel(context.accountOverview(), context.overview(),
                        context.listingPreference(), context.worker(), java.time.Clock.systemUTC()));
        FxStatusBarRegistry.register(statusBar);
        perspectives.setOnFailure(statusBar::showMessage);
        statusBar.setTaskbar(new demo.ui.fx.shell.WindowTaskbar(host.activeProperty()));
        root.setBottom(statusBar);
        root.setCenter(host);
        installEdgeResize(root, stage);
        demo.ui.fx.theme.ThemeManager.get().style(scene);
        demo.ui.fx.ui.TooltipDelay.get().install();
        installShortcuts(stage, scene);
        stage.setTitle("AiTrader");
        stage.setScene(scene);
        WindowPlacement placement = storedPlacement();
        if (placement == null) {
            stage.setX(visual.getMinX() + (visual.getWidth() - scene.getWidth()) / 2);
            stage.setY(visual.getMinY() + (visual.getHeight() - scene.getHeight()) / 2);
        } else {
            stage.setX(placement.x());
            stage.setY(placement.y());
            stage.setWidth(placement.width());
            stage.setHeight(placement.height());
        }
        stage.show();
        if (placement != null && placement.maximized()) toggleMaximize(stage);
        followPlacement(stage);
        // On Windows the undecorated stage becomes a standard window for Snap and FancyZones; the look stays.
        demo.ui.fx.window.NativeWindows.attach(stage);
        stage.setOnCloseRequest(event -> {
            shortcuts.close();
            host.close();
        });
    }

    private HBox createTitleBar(Stage stage, Scene scene) {
        Button menu = iconButton(Icons.MENU, 16, "Menü");
        ContextMenu hamburger = FxHamburgerMenu.build(scene, perspectives, context.connection(), openSettings, shortcuts,
                kind -> demo.ui.fx.research.ResearchPanels.offered(context, kind));
        menu.setOnAction(event -> hamburger.show(menu, Side.BOTTOM, 0, 0));
        // The menu button sits centred over the left tool rail (34 wide, bar padding 6, button 30,
        // spacing 6), so the search starts flush with the rail's right edge.
        HBox.setMargin(menu, new Insets(0, -4, 0, -4));
        // The program name is only a backdrop: centred in the bar, taking no room and no clicks.
        Label title = new Label("AiTrader");
        title.getStyleClass().addAll("app-title", "app-title-backdrop");
        title.setManaged(false);
        title.setMouseTransparent(true);
        search = new GlobalSearch(context, perspectives);
        search.showShortcut(shortcuts.display(DeskShortcuts.SEARCH));
        PerspectiveTabs tabs = new PerspectiveTabs(perspectives);
        HBox.setMargin(tabs, new Insets(0, 0, 0, 12));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button minimize = windowButton(Icons.MINIMIZE, "Minimieren");
        minimize.setTooltip(shortcuts.tooltip(DeskShortcuts.WINDOW_MINIMIZE, "Minimieren"));
        minimize.setOnAction(event -> stage.setIconified(true));
        Button maximize = windowButton(Icons.EXPAND, "Maximieren");
        maximize.setTooltip(shortcuts.tooltip(DeskShortcuts.WINDOW_MAXIMIZE, "Maximieren"));
        maximize.setOnAction(event -> toggleMaximize(stage));
        Button close = windowButton(Icons.CLOSE, "Schließen");
        close.getStyleClass().add("win-close");
        close.setOnAction(event -> {
            host.close();
            stage.close();
        });
        demo.ui.fx.header.FxClockLabel clock = new demo.ui.fx.header.FxClockLabel();
        // Interest rates and the dollar sit left of the clock. Search, clock and window buttons never give them
        // room; the tabs do, down to a short name each, and below that the figures leave whole, outermost first.
        demo.ui.fx.header.FxMarketFacts facts = new demo.ui.fx.header.FxMarketFacts(
                () -> demo.ui.fx.research.news.MarketIntel.get().context(), context.overview(), context.connection(), context.worker());
        HBox bar = new HBox(6) {
            @Override protected void layoutChildren() {
                double others = prefWidth(-1) - tabs.prefWidth(-1) - facts.shownWidth(getSpacing());
                double tabsKeep = Math.min(tabs.prefWidth(-1), tabs.getChildren().size() * TAB_KEEPS);
                facts.fit(getWidth() - others - tabsKeep, getSpacing());
                super.layoutChildren();
                title.autosize();
                double width = title.getWidth();
                double x = Math.round((getWidth() - width) / 2);
                title.relocate(x, Math.round((getHeight() - title.getHeight()) / 2));
                // The name shows whole or not at all: it goes as soon as the tabs (with their plus button)
                // or the figures and the clock come within the clearance, never half covered.
                title.setVisible(titleFits(x, width, tabs.getBoundsInParent().getMaxX(),
                        spacer.getBoundsInParent().getMaxX()));
            }
        };
        bar.getChildren().addAll(title, menu, search, tabs, spacer);
        bar.getChildren().addAll(facts.items());
        bar.getChildren().addAll(clock, minimize, maximize, close);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("title-bar");
        installDrag(bar, stage);
        return bar;
    }

    /** The width a tab keeps, name and close button, before the figures beside the clock leave instead. */
    static final double TAB_KEEPS = 95;

    /** Free room the program name needs on each side before it is shown in the title bar. */
    static final double TITLE_CLEARANCE = 40;

    /**
     * Whether the centred program name has room: {@code leftEnd} is where the tabs end and
     * {@code rightStart} where the controls on the right begin, both in the bar's coordinates.
     */
    static boolean titleFits(double x, double width, double leftEnd, double rightStart) {
        return leftEnd + TITLE_CLEARANCE <= x && x + width + TITLE_CLEARANCE <= rightStart;
    }

    private static Button iconButton(String icon, double size, String tooltip) {
        Button button = new Button();
        button.setGraphic(Icons.of(icon, size));
        button.getStyleClass().add("icon-button");
        button.setTooltip(new Tooltip(tooltip));
        button.setFocusTraversable(false);
        return button;
    }

    private static Button windowButton(String icon, String tooltip) {
        Button button = iconButton(icon, 12, tooltip);
        button.getStyleClass().add("win-btn");
        return button;
    }

    private boolean nativeDrag;

    private void installDrag(HBox bar, Stage stage) {
        bar.setOnMousePressed(e -> {
            nativeDrag = false;
            if (isOnBar(e)) {
                dragOffsetX = e.getScreenX() - stage.getX();
                dragOffsetY = e.getScreenY() - stage.getY();
            }
        });
        bar.setOnMouseDragged(e -> {
            if (!isOnBar(e) || nativeDrag) return;
            if (maximized) {
                double relX = dragOffsetX / stage.getWidth();
                toggleMaximize(stage);
                dragOffsetX = relX * stage.getWidth();
                dragOffsetY = e.getScreenY() - stage.getY();
                stage.setX(e.getScreenX() - dragOffsetX);
                stage.setY(e.getScreenY() - dragOffsetY);
            }
            // The first drag event hands the move to Windows: its own loop runs until the button is released,
            // so Snap and FancyZones see a regular drag. Clicks and double-clicks never reach this point.
            if (e.isPrimaryButtonDown() && demo.ui.fx.window.NativeWindows.handle(stage).isPresent()) {
                nativeDrag = true;
                e.consume();
                javafx.application.Platform.runLater(() -> demo.ui.fx.window.NativeWindows.beginMove(stage));
                return;
            }
            stage.setX(e.getScreenX() - dragOffsetX);
            stage.setY(e.getScreenY() - dragOffsetY);
        });
        bar.setOnMouseReleased(e -> nativeDrag = false);
        bar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && isOnBar(e)) toggleMaximize(stage);
        });
    }

    private boolean isOnBar(MouseEvent e) {
        Object target = e.getTarget();
        if (target instanceof Node node) {
            while (node != null) {
                if (node instanceof javafx.scene.control.ButtonBase || node instanceof javafx.scene.control.TextField
                        || node.getStyleClass().contains("perspective-tab")) return false;
                node = node.getParent();
            }
        }
        return true;
    }

    /** The place of last time, or null when there is none or today's screens no longer show it. */
    private WindowPlacement storedPlacement() {
        if (placements == null) return null;
        java.util.List<WindowPlacement.Area> screens = Screen.getScreens().stream().map(Screen::getVisualBounds)
                .map(area -> new WindowPlacement.Area(area.getMinX(), area.getMinY(), area.getWidth(), area.getHeight())).toList();
        return placements.load().flatMap(stored -> stored.onScreens(screens)).orElse(null);
    }

    /** Write the place a moment after the window stopped moving, and once more when it closes. */
    private void followPlacement(Stage stage) {
        if (placements == null) return;
        javafx.animation.PauseTransition quiet = new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
        quiet.setOnFinished(event -> savePlacement(stage));
        javafx.beans.value.ChangeListener<Object> moved = (observable, before, now) -> quiet.playFromStart();
        stage.xProperty().addListener(moved);
        stage.yProperty().addListener(moved);
        stage.widthProperty().addListener(moved);
        stage.heightProperty().addListener(moved);
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDING, event -> {
            quiet.stop();
            savePlacement(stage);
        });
    }

    private void savePlacement(Stage stage) {
        // A minimized window reports a place far outside every screen; that is not where the user put it.
        if (stage.isIconified()) return;
        WindowPlacement now = maximized ? new WindowPlacement(restoreX, restoreY, restoreW, restoreH, true)
                : new WindowPlacement(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight(), false);
        if (now.width() < WindowPlacement.MIN_WIDTH || now.height() < WindowPlacement.MIN_HEIGHT) return;
        placements.save(now);
    }

    private void toggleMaximize(Stage stage) {
        if (maximized) {
            stage.setX(restoreX);
            stage.setY(restoreY);
            stage.setWidth(restoreW);
            stage.setHeight(restoreH);
            maximized = false;
        } else {
            restoreX = stage.getX();
            restoreY = stage.getY();
            restoreW = stage.getWidth();
            restoreH = stage.getHeight();
            // The screen the window is on, not always the primary one.
            Rectangle2D bounds = Screen.getScreensForRectangle(restoreX, restoreY, restoreW, restoreH).stream().findFirst()
                    .orElse(Screen.getPrimary()).getVisualBounds();
            stage.setX(bounds.getMinX());
            stage.setY(bounds.getMinY());
            stage.setWidth(bounds.getWidth());
            stage.setHeight(bounds.getHeight());
            maximized = true;
        }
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
            double minW = 760, minH = 480;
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

    /** Named desk commands; the key bindings come from the user's settings and rebind at once. */
    private void installShortcuts(Stage stage, Scene scene) {
        shortcuts.on(DeskShortcuts.SEARCH, search::activate)
                .on(DeskShortcuts.SEARCH_ALTERNATIVE, search::activate)
                .on(DeskShortcuts.PERSPECTIVE_NEW, () -> perspectives.execute(new WorkspaceCommand.CreatePerspective("Neu", null)))
                .on(DeskShortcuts.PERSPECTIVE_CLOSE,
                        () -> perspectives.execute(new WorkspaceCommand.ClosePerspective(perspectives.activeId())))
                .on(DeskShortcuts.PERSPECTIVE_NEXT, () -> cycle(1))
                .on(DeskShortcuts.PERSPECTIVE_PREVIOUS, () -> cycle(-1))
                .on(DeskShortcuts.CHART_NEW, () -> perspectives.execute(WorkspaceCommand.OpenPanel.fresh(PanelKind.CHART)))
                .on(DeskShortcuts.CHART_RESET, () -> focusedChart(scene).ifPresent(CandleChart::resetView))
                .on(DeskShortcuts.WINDOW_MAXIMIZE, () -> toggleMaximize(stage))
                .on(DeskShortcuts.WINDOW_MINIMIZE, () -> stage.setIconified(true))
                .on(DeskShortcuts.SETTINGS, openSettings);
        for (PanelKind kind : PanelKind.values()) {
            if (shortcuts.shortcuts().action(DeskShortcuts.view(kind)).isEmpty()) continue;
            // Opening the order ticket only shows the form; sending always needs its own confirmation.
            shortcuts.on(DeskShortcuts.view(kind), () -> perspectives.execute(showView(kind)));
        }
        for (int number = 1; number <= DeskShortcuts.PERSPECTIVE_SLOTS; number++) {
            int index = number - 1;
            shortcuts.on(DeskShortcuts.perspective(number), () -> {
                if (index < perspectives.tabs().size()) {
                    perspectives.execute(new WorkspaceCommand.ActivatePerspective(perspectives.tabs().get(index).id()));
                }
            });
        }
        shortcuts.install(scene);
    }

    /** The chart holding the focus, otherwise the first visible chart of the active perspective. */
    private static java.util.Optional<CandleChart> focusedChart(Scene scene) {
        for (Node node = scene.getFocusOwner(); node != null; node = node.getParent()) {
            if (node instanceof CandleChart chart) return java.util.Optional.of(chart);
        }
        return firstVisibleChart(scene.getRoot());
    }

    private static java.util.Optional<CandleChart> firstVisibleChart(Node node) {
        if (!node.isVisible()) return java.util.Optional.empty();
        if (node instanceof CandleChart chart) return java.util.Optional.of(chart);
        if (node instanceof javafx.scene.Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                var found = firstVisibleChart(child);
                if (found.isPresent()) return found;
            }
        }
        return java.util.Optional.empty();
    }

    /**
     * Shortcut for a view: an instrument-bound kind brings its last window forward or, without
     * one, opens a fresh window with the instrument in focus; other kinds open as before.
     */
    private WorkspaceCommand showView(PanelKind kind) {
        if (!kind.instrumentBound()) return WorkspaceCommand.OpenPanel.of(kind);
        java.util.List<com.aresstack.aitrader.application.workspace.PanelState> panels = perspectives.active().state().panels()
                .stream().filter(panel -> panel.kind() == kind).toList();
        return panels.isEmpty() ? WorkspaceCommand.OpenPanel.fresh(kind)
                : new WorkspaceCommand.ShowTool(panels.get(panels.size() - 1).panelId(), true);
    }

    private void cycle(int offset) {
        var tabs = perspectives.tabs();
        if (tabs.isEmpty()) return;
        int index = 0;
        for (int i = 0; i < tabs.size(); i++) if (tabs.get(i).id().equals(perspectives.activeId())) index = i;
        int next = ((index + offset) % tabs.size() + tabs.size()) % tabs.size();
        perspectives.execute(new WorkspaceCommand.ActivatePerspective(tabs.get(next).id()));
    }
}
