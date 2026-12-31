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
import demo.ui.fx.shell.ProgramFrame;
import demo.ui.fx.shell.TitleBar;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

/**
 * Undecorated main window: compact title bar (menu, perspective tabs, name, global search, figures,
 * clock, window controls), the perspective host in the centre and the account status bar below.
 */
public class MainWindow {
    private final DesktopContext context;
    private final FxPerspectives perspectives;
    private final PerspectiveHost host;
    private final Runnable openSettings;
    private final FxShortcuts shortcuts;
    private FxErrorHandler errorHandler;
    private FxStatusBar statusBar;
    private GlobalSearch search;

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

    public FxShortcuts shortcuts() {
        return shortcuts;
    }

    public FxErrorHandler errorHandler() {
        return errorHandler;
    }

    /** Fills the window that is on the screen already. */
    public void show(ProgramFrame frame) {
        Stage stage = frame.stage();
        Scene scene = frame.scene();
        errorHandler = new FxErrorHandler(stage,
                context.research().find(com.aresstack.aitrader.application.notify.Notifications.class).orElse(null));
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> errorHandler.handle(throwable));
        BorderPane root = new BorderPane();
        root.setTop(createTitleBar(frame));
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
        demo.ui.fx.theme.ThemeManager.get().style(scene);
        demo.ui.fx.ui.TooltipDelay.get().install();
        installShortcuts(frame);
        frame.fill(root);
        stage.setOnCloseRequest(event -> {
            shortcuts.close();
            host.close();
        });
    }

    private TitleBar createTitleBar(ProgramFrame frame) {
        Stage stage = frame.stage();
        Button menu = iconButton(Icons.MENU, 16, "Menü");
        WindowMenu windows = new WindowMenu(perspectives, shortcuts, host::offers).onFreeArea(host);
        ContextMenu hamburger = FxHamburgerMenu.build(frame.scene(), windows, context.connection(), openSettings, shortcuts);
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
        maximize.setOnAction(event -> frame.toggleMaximize());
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
        frame.moveBy(bar, MainWindow::isOnBar);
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

    /** Whether a press there takes hold of the window: not on a button, the search or a tab. */
    private static boolean isOnBar(Node target) {
        for (Node node = target; node != null; node = node.getParent()) {
            if (node instanceof javafx.scene.control.ButtonBase || node instanceof javafx.scene.control.TextField
                    || node instanceof GlobalSearch || node.getStyleClass().contains("perspective-tab")) return false;
        }
        return true;
    }

    /** Named desk commands; the key bindings come from the user's settings and rebind at once. */
    private void installShortcuts(ProgramFrame frame) {
        Stage stage = frame.stage();
        Scene scene = frame.scene();
        shortcuts.on(DeskShortcuts.SEARCH, search::activate)
                .on(DeskShortcuts.SEARCH_ALTERNATIVE, search::activate)
                .on(DeskShortcuts.PERSPECTIVE_NEW, () -> perspectives.execute(new WorkspaceCommand.CreatePerspective("Neu", null)))
                .on(DeskShortcuts.PERSPECTIVE_CLOSE,
                        () -> perspectives.execute(new WorkspaceCommand.ClosePerspective(perspectives.activeId())))
                .on(DeskShortcuts.PERSPECTIVE_NEXT, () -> cycle(1))
                .on(DeskShortcuts.PERSPECTIVE_PREVIOUS, () -> cycle(-1))
                .on(DeskShortcuts.CHART_NEW, () -> perspectives.execute(WorkspaceCommand.OpenPanel.fresh(PanelKind.CHART)))
                .on(DeskShortcuts.CHART_RESET, () -> focusedChart(scene).ifPresent(CandleChart::resetView))
                .on(DeskShortcuts.WINDOW_MAXIMIZE, frame::toggleMaximize)
                .on(DeskShortcuts.WINDOW_MINIMIZE, () -> stage.setIconified(true))
                .on(DeskShortcuts.WINDOWS_RESET, () -> perspectives.execute(new WorkspaceCommand.ResetPerspective(perspectives.activeId())))
                .onFirst(DeskShortcuts.TAB_APART, () -> host.active().tabs().apart())
                .onFirst(DeskShortcuts.TAB_LEFT, () -> host.active().tabs().shift(-1))
                .onFirst(DeskShortcuts.TAB_RIGHT, () -> host.active().tabs().shift(1))
                .on(DeskShortcuts.SETTINGS, openSettings);
        host.setShortcuts(shortcuts);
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

    /** The keys of a view do what its entry in the menu does. A new chart has keys of its own, these bring the last one forward. */
    private WorkspaceCommand showView(PanelKind kind) {
        if (kind != PanelKind.CHART) return WorkspaceCommand.OpenPanel.named(kind);
        return perspectives.active().state().panels().stream().filter(panel -> panel.kind() == kind).reduce((before, last) -> last)
                .<WorkspaceCommand>map(last -> new WorkspaceCommand.ShowTool(last.panelId(), true)).orElseGet(() -> WorkspaceCommand.OpenPanel.fresh(kind));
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
