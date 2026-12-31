package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveSet;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** The whole application in demo mode at a fixed moment, for tests of what an advisor or a lesson does in it. */
public final class DemoDesk implements AutoCloseable {
    /**
     * The perspective a test finds itself in: watchlist, indices and news at the sides, chart, price and event calendar in
     * the middle. It belongs to the tests, so the built-in perspectives can change without them.
     */
    public static final String DESK = "desk";

    private final Properties before = (Properties) System.getProperties().clone();
    private final Path home;
    private AiTraderApplication application;
    private Stage stage;

    private DemoDesk(Path home) {
        this.home = home;
    }

    public static DemoDesk open(Path home) throws Exception {
        return open(home, "2026-03-02T11:30:00Z");
    }

    /**
     * At another moment, e.g. a second start over the same folder some time later. The first one opens with the
     * perspective {@link #DESK} instead of the start page, a later one with what was open last.
     */
    public static DemoDesk open(Path home, String time) throws Exception {
        return open(home, time, started -> { });
    }

    /** @param beforeLogin looks at the windows as they come back before the connection stands; on the JavaFX thread */
    public static DemoDesk open(Path home, String time, Consumer<DemoDesk> beforeLogin) throws Exception {
        DemoDesk desk = start(furnished(home), time, beforeLogin);
        // A test sees only the alarms it has set, in the list as well as in the charts.
        desk.services().find(AlertDesk.class).ifPresent(alarms -> alarms.all().stream().map(Alert::id).filter(id -> id.startsWith("demo-")).forEach(alarms::remove));
        return desk;
    }

    /** With the alarms the demo sets on its first start, so that there is something to look at. */
    public static DemoDesk openWithAlarms(Path home) throws Exception {
        return start(furnished(home), "2026-03-02T11:30:00Z");
    }

    /** Puts the perspective of the tests into a folder in which the program has not been started yet. */
    private static Path furnished(Path home) {
        Path file = home.resolve("perspectives.json");
        if (Files.exists(file)) return home;
        List<PanelConfiguration> central = List.of(window(PanelKind.CHART, 0, 0, 1, 0.62),
                window(PanelKind.QUOTE, 0, 0.62, 0.4, 0.38), window(PanelKind.EVENT_CALENDAR, 0.4, 0.62, 0.6, 0.38));
        List<WorkspaceConfiguration> perspectives = new ArrayList<>(PerspectiveTemplates.all());
        List<String> known = perspectives.stream().map(WorkspaceConfiguration::id).toList();
        perspectives.add(1, new WorkspaceConfiguration(DESK, "Arbeitsplatz", PerspectiveTemplates.defaultTools(),
                PerspectiveTemplates.panels(Set.of(PanelKind.WATCHLIST, PanelKind.INDICES, PanelKind.NEWS), central), Map.of()));
        new JsonWorkspaceStore(file).save(new PerspectiveSet(perspectives, DESK, known));
        return home;
    }

    private static PanelConfiguration window(PanelKind kind, double x, double y, double width, double height) {
        return new PanelConfiguration(kind, kind.instrumentBound() ? WorkspaceState.DEFAULT_GROUP : null, null, 0, 0,
                PanelBounds.share(x, y, width, height), false);
    }

    /** As the user finds it after the start: with the start page, or with what was open last, and with the alarms of the demo. */
    public static DemoDesk start(Path home, String time) throws Exception {
        return start(home, time, started -> { });
    }

    private static DemoDesk start(Path home, String time, Consumer<DemoDesk> beforeLogin) throws Exception {
        DemoDesk desk = new DemoDesk(home);
        System.setProperty(DemoMode.PROPERTY, "true");
        System.setProperty(DemoMode.TIME_PROPERTY, time);
        System.setProperty("aitrader.home", home.toString());
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        AiTraderApplication application = new AiTraderApplication();
        desk.application = application;
        desk.stage = onFx(() -> {
            Stage created = new Stage();
            application.start(created);
            created.setWidth(1500);
            created.setHeight(900);
            desk.stage = created;
            beforeLogin.accept(desk);
            return created;
        });
        if (DemoMode.connects()) desk.awaitLogin();
        return desk;
    }

    /** The program between its start and the login: the windows are there, but nobody has let the prices in yet, see {@link #login}. */
    public static DemoDesk signedOut(Path home) throws Exception {
        System.setProperty(DemoMode.LOGIN_PROPERTY, "later");
        try {
            DemoDesk desk = start(furnished(home), "2026-03-02T11:30:00Z");
            // What closing it brings back counts for the next test, and that one logs in as usual.
            desk.before.remove(DemoMode.LOGIN_PROPERTY);
            return desk;
        } finally {
            System.clearProperty(DemoMode.LOGIN_PROPERTY);
        }
    }

    /** Does what "Anmelden" does in any window and waits for the connection. */
    public void login() throws Exception {
        onFx(() -> {
            application.context().connection().connect();
            return null;
        });
        awaitLogin();
    }

    private void awaitLogin() throws Exception {
        await("the demo connects", () -> onFx(() -> application.context().connection().state() == ConnectionController.State.CONNECTED));
    }

    public AiTraderApplication application() {
        return application;
    }

    public Stage stage() {
        return stage;
    }

    /** A security of the demo market. */
    public Instrument instrument(String id) {
        return application.demoBroker().market().resolve(id).orElseThrow();
    }

    /** What a security costs on its first venue. */
    public BigDecimal price(Instrument instrument) {
        return application.demoBroker().market().load(DemoMarket.listing(instrument, instrument.exchangeIds().getFirst())).last().orElseThrow().price();
    }

    /** Sets the price of a security on its first venue and tells it to everybody who follows it. */
    public void price(Instrument instrument, String price) {
        application.demoBroker().supply().market().quote(DemoMarket.listing(instrument, instrument.exchangeIds().getFirst()), price, price);
    }

    /** The invented depot: orders and positions a test puts in and executes. */
    public com.aresstack.aitrader.adapter.demo.trading.data.DemoAccount account() {
        return application.demoBroker().supply().account();
    }

    /** What the windows of the running program work with. */
    public demo.ui.fx.workspace.DesktopContext context() {
        return application.context();
    }

    /** The perspectives of the running program with their windows. */
    public demo.ui.fx.workspace.FxPerspectives perspectives() {
        return application.workspaces();
    }

    /** The windows in front: what is in focus, and commands like the ones a click gives. */
    public demo.ui.fx.workspace.FxWorkspace workspace() {
        return application.workspaces().active();
    }

    /** The frame of a window of the middle, wherever it stands; null for one at the side and for one that is not there. */
    public demo.ui.fx.window.DockWidget frame(String panelId) {
        return application.desk().active().panels().widget(panelId);
    }

    /** What a window shows, with its title. */
    public demo.ui.fx.panel.WorkspacePanel panel(String panelId) {
        return application.desk().active().registry().existing(panelId).orElseThrow();
    }

    /** What the features of the running program offer each other. */
    public ResearchServices services() {
        return application.context().research();
    }

    /** Does what a click somewhere in the program does, waits for it and names the window it was about. */
    public String run(WorkspaceCommand command) throws Exception {
        String reference = application.workspaces().execute(command).get(30, TimeUnit.SECONDS).reference();
        // The windows of a perspective come one after another when it is shown for the first time; a test looks at them at once.
        onFx(() -> {
            application.desk().active().complete();
            return null;
        });
        return reference;
    }

    /** Calls one of the desk's tools as a model would. */
    public String call(String tool, Map<String, Object> arguments) throws Exception {
        DeskToolResult result = application.toolbox().find(tool).orElseThrow().call(arguments);
        return ((DeskToolResult.Text) result).text();
    }

    /** Moves a price of the demo: every window, the practice account and the demo depots see it at once. */
    public void quote(Listing listing, String bid, String ask) {
        application.demoBroker().supply().market().quote(listing, bid, ask);
        application.demoBroker().supply().tick();
    }

    /** The control with this id in any open window, dialogs included; empty while there is none on screen. */
    public static <T extends Node> Optional<T> control(String id, Class<T> kind) {
        for (Window window : List.copyOf(Window.getWindows())) {
            if (!window.isShowing() || window.getScene() == null || window.getScene().getRoot() == null) continue;
            for (Node found : window.getScene().getRoot().lookupAll("#" + id)) {
                if (kind.isInstance(found) && shown(found)) return Optional.of(kind.cast(found));
            }
        }
        return Optional.empty();
    }

    private static boolean shown(Node node) {
        for (Node step = node; step != null; step = step.getParent()) {
            if (!step.isVisible()) return false;
        }
        return true;
    }

    /** Waits for a button that can be pressed and presses it, without waiting for what it opens. */
    public static void press(String id) throws Exception {
        await(id + " can be pressed", () -> onFx(() -> control(id, ButtonBase.class).filter(button -> !button.isDisabled()).isPresent()));
        Platform.runLater(() -> control(id, ButtonBase.class).orElseThrow().fire());
    }

    /** Keeps a picture of the main window in build/ui-preview. */
    public void shot(String name) throws Exception {
        onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            Spotlight.get().place();
            UiPreview.write(stage.getScene().getRoot(), name);
            return null;
        });
    }

    public static void await(String what, Callable<Boolean> condition) throws Exception {
        await(what, Duration.ofSeconds(30), condition);
    }

    /** For what the program works out in the background for a while; beside other tests that takes several times as long. */
    public static void await(String what, Duration patience, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + patience.toMillis();
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("not in time: " + what);
            Thread.sleep(50);
        }
    }

    public static <T> T onFx(Callable<T> operation) throws Exception {
        if (Platform.isFxApplicationThread()) return operation.call();
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(60, TimeUnit.SECONDS);
        } catch (ExecutionException failure) {
            throw failure.getCause() instanceof Exception cause ? cause : failure;
        } catch (TimeoutException stuck) {
            AssertionError busy = new AssertionError("the JavaFX thread has been busy for a minute, with this:");
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                if (thread.getName().equals("JavaFX Application Thread")) busy.setStackTrace(stack);
            });
            throw busy;
        }
    }

    @Override public void close() throws Exception {
        onFx(() -> {
            Spotlight.get().clear();
            if (stage != null) stage.close();
            application.stop();
            return null;
        });
        demo.ui.fx.research.news.MarketIntel.get().uninstall();
        System.setProperties(before);
        // One that was opened signed out has remembered it; the next one connects again.
        System.clearProperty(DemoMode.LOGIN_PROPERTY);
        settle(home);
    }

    /** Waits until nobody writes to the folder any more: some files are saved in the background, and the test deletes it next. */
    static void settle(Path home) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        String last = null;
        while (System.currentTimeMillis() < deadline) {
            String now = files(home);
            if (now != null && now.equals(last)) return;
            last = now;
            Thread.sleep(150);
        }
    }

    /** How many files there are and when the last one was written; null while one is being replaced. */
    private static String files(Path home) {
        try (Stream<Path> all = Files.walk(home)) {
            List<Path> files = all.toList();
            long newest = 0;
            for (Path file : files) {
                if (file.toString().endsWith(".tmp")) return null;
                newest = Math.max(newest, Files.getLastModifiedTime(file).toMillis());
            }
            return files.size() + " " + newest;
        } catch (IOException | UncheckedIOException changing) {
            return null;
        }
    }
}
