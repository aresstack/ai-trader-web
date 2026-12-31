package demo.ui.fx.trading;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.Theme;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * The desktop around a trading view in a test: toolkit, a real workspace with its command bus
 * and a context that carries the given desk. Work of the views runs on the calling thread, so a
 * step is finished when it returns.
 */
public final class FxHarness implements AutoCloseable {
    public final DesktopContext context;
    public final FxWorkspace workspace;
    private final FxPerspectives perspectives;
    private final Perspectives store;
    private final ExecutorService busWorker;
    private Stage stage;

    private FxHarness(DesktopContext context, FxPerspectives perspectives, Perspectives store, ExecutorService busWorker) {
        this.busWorker = busWorker;
        this.context = context;
        this.perspectives = perspectives;
        this.workspace = perspectives.active();
        this.store = store;
    }

    static void startToolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
    }

    /**
     * @param instruments what the broker search knows, each with its listings
     */
    public static FxHarness create(Path home, TradingDesk desk, Map<Instrument, List<Listing>> instruments) throws Exception {
        startToolkit();
        System.setProperty("aitrader.home", home.toString());
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        AccountDataPort accounts = new AccountDataPort() {
            @Override public List<AccountId> accounts() { return List.of(); }
            @Override public com.aresstack.aitrader.domain.AccountPortfolio portfolio(AccountId account) { return null; }
            @Override public List<com.aresstack.aitrader.domain.AccountCash> cash(AccountId account) { return List.of(); }
        };
        MarketOverview overview = new MarketOverview(
                query -> instruments.keySet().stream().filter(instrument -> instrument.id().equalsIgnoreCase(query)
                        || instrument.wkn().equalsIgnoreCase(query) || instrument.name().toLowerCase().contains(query.toLowerCase())).toList(),
                instrument -> instruments.getOrDefault(instrument, List.of()), null, null, List::of);
        Watchlists watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        Perspectives store = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        store.load();
        return onFx(() -> {
            ConnectionController connection = new ConnectionController(broker);
            ExecutorService busWorker = Executors.newSingleThreadExecutor();
            WorkspaceCommandBus bus = new WorkspaceCommandBus(store, overview, ListingPreference.first(), watchlists, null, busWorker);
            FxPerspectives perspectives = new FxPerspectives(store, bus);
            DesktopContext context = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""), watchlists,
                    new AccountOverviewController(accounts, connection), connection, ListingPreference.first(), Runnable::run, null,
                    null, null, null, null, null, null, null, null, desk);
            return new FxHarness(context, perspectives, store, busWorker);
        });
    }

    /** Put an instrument into focus the way a click in a chart or watchlist does. */
    public void focus(Instrument instrument, Listing listing) throws Exception {
        workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing)).get(60, TimeUnit.SECONDS);
        onFx(() -> null);
    }

    /** Like the program does it: the window is there first, then the view comes into it. */
    public void show(Parent root, Theme theme, double width, double height) throws Exception {
        onFx(() -> {
            if (stage != null) stage.close();
            stage = new Stage();
            BorderPane frame = new BorderPane();
            Scene scene = new Scene(frame, width, height);
            theme.apply(scene);
            stage.setScene(scene);
            stage.show();
            frame.setCenter(root);
            frame.applyCss();
            frame.layout();
            return null;
        });
    }

    public static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("condition not met in time");
            Thread.sleep(50);
        }
    }

    public static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    @Override public void close() throws Exception {
        onFx(() -> {
            if (stage != null) stage.close();
            perspectives.close();
            return null;
        });
        store.close();
        busWorker.shutdownNow();
        System.clearProperty("aitrader.home");
    }
}
