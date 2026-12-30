package demo.ui.fx;

import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WindowPlaces.Arrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.header.FxStatusBar;
import demo.ui.fx.header.FxStatusBarRegistry;
import demo.ui.fx.menu.FxHamburgerMenu;
import demo.ui.fx.menu.WindowMenu;
import demo.ui.fx.search.DeskEntries;
import demo.ui.fx.shell.GlobalSearch;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.shell.PerspectiveTabs;
import demo.ui.fx.shell.TitleBar;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.window.WindowPlacement;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.geometry.Rectangle2D;
import javafx.geometry.Side;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * Undecorated main window: compact title bar (menu, perspective tabs, name, global search, figures,
 * clock, window controls), the perspective host in the centre and the account status bar below.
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
        errorHandler = new FxErrorHandler(stage,
                context.research().find(com.aresstack.aitrader.application.notify.Notifications.class).orElse(null));
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> errorHandler.handle(throwable));
        BorderPane root = new BorderPane();
        Rectangle2D visual = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(root, Math.min(1500, visual.getWidth() * 0.92), Math.min(900, visual.getHeight() * 0.92));
        root.setTop(createTitleBar(stage, scene));
        statusBar = new FxStatusBar(context.connection(), context.accountOverview(),
                new demo.ui.fx.account.PositionValuationModel(context.accountOverview(), context.overview(),
                        context.listingPreference(), context.worker(), java.time.Clock.systemUTC(), context.research().findOr(
                        com.aresstack.aitrader.application.currency.CurrencyRates.class, com.aresstack.aitrader.application.currency.CurrencyRates.none())));
        FxStatusBarRegistry.register(statusBar);
        perspectives.setOnFailure(statusBar::showMessage);
        statusBar.setTaskbar(new demo.ui.fx.shell.WindowTaskbar(host.activeProperty()));
        root.setBottom(statusBar);
        root.setCenter(host);
        context.research().find(demo.ui.fx.notify.NoticeCenter.class).ifPresent(notices -> notices.attach(stage, root, statusBar));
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

    private TitleBar createTitleBar(Stage stage, Scene scene) {
        Button menu = iconButton(Icons.MENU, 16, "Menü");
        WindowMenu windows = new WindowMenu(perspectives, shortcuts, host::offers).onFreeArea(host);
        ContextMenu hamburger = FxHamburgerMenu.build(scene, windows, context.connection(), openSettings, shortcuts);
        menu.setOnAction(event -> hamburger.show(menu, Side.BOTTOM, 0, 0));
        demo.ui.fx.present.AdvisorMay.open(menu, hamburger);
        context.research().find(ProgramSearch.class).ifPresent(program ->
                DeskEntries.register(program, perspectives, shortcuts, host::offers, context.connection()));
        search = new GlobalSearch(context, perspectives);
        search.showShortcut(shortcuts.display(DeskShortcuts.SEARCH));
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
        demo.ui.fx.header.FxMarketFacts facts = new demo.ui.fx.header.FxMarketFacts(
                () -> demo.ui.fx.research.news.MarketIntel.get().context(), context.overview(), context.connection(), context.worker());
        java.util.List<Node> controls = new java.util.ArrayList<>(java.util.List.of(new demo.ui.fx.header.FxClockLabel(), minimize, maximize, close));
        // What the program has told, behind a bell of its own; the one in the clock strikes the hours.
        context.research().find(demo.ui.fx.notify.NoticeCenter.class).ifPresent(notices -> controls.addFirst(notices.bell()));
        TitleBar bar = new TitleBar(menu, new PerspectiveTabs(perspectives), search, facts, controls.toArray(Node[]::new));
        installDrag(bar, stage);
        return bar;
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

    private void installDrag(Region bar, Stage stage) {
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
                        || node instanceof GlobalSearch || node.getStyleClass().contains("perspective-tab")) return false;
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
                .on(DeskShortcuts.WINDOWS_RESET, () -> perspectives.execute(new WorkspaceCommand.ResetPerspective(perspectives.activeId())))
                .on(DeskShortcuts.SETTINGS, openSettings);
        for (Arrangement arrangement : Arrangement.values()) {
            shortcuts.on(DeskShortcuts.arrange(arrangement), () -> perspectives.execute(new WorkspaceCommand.ArrangeWindows(arrangement)));
        }
        host.undoHint().connect(scene, shortcuts);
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
                .stream().filter(panel -> panel.kind() == kind.window()).toList();
        if (panels.isEmpty()) return WorkspaceCommand.OpenPanel.fresh(kind);
        // An entry that is a tab of a window finds its window by itself and turns it to that tab.
        return new WorkspaceCommand.ShowTool(kind == kind.window() ? panels.get(panels.size() - 1).panelId() : kind.id(), true);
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
