package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.ExplorerMode;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Workspace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.assistant.AssistantPane;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.explorer.MarketExplorer;
import demo.ui.fx.panel.OrderPanel;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.shell.WorkspaceShell;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** End-to-end through the new shell: search → selection → chart, order ticket, watchlist, persistence. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WorkspaceShellTest {
    @TempDir Path home;

    @Test void searchHitDrivesChartOrderAndWatchlistThroughCommands() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Instrument first = new Instrument("FIRST", "Synthetic fund", "", "");
        Instrument selected = new Instrument("INDEX", "Synthetic index", "IX", "", "", "IDX123", null,
                List.of("IX"), "SIX", "Index");
        Listing listing = new Listing(new ListingId("INDEX.IX"), "INDEX", "IX", "Index exchange", "EUR", null);
        CountDownLatch subscribed = new CountDownLatch(1);
        AtomicReference<Listing> requested = new AtomicReference<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing value, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }
            @Override public Subscription subscribe(Listing value, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                requested.set(value);
                subscribed.countDown();
                return () -> { };
            }
        };
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return List.of(first, selected); }
            @Override public InstrumentSearchResult find(String query) {
                return new InstrumentSearchResult(List.of(first, selected), 3, List.of("MISSING"), 0);
            }
        };
        MarketOverview overview = new MarketOverview(search,
                instrument -> instrument.equals(selected) ? List.of(listing) : List.of(),
                history, value -> null, List::of);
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
        ExecutorService worker = Executors.newCachedThreadPool();
        Watchlists watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        Workspace core = new Workspace(WorkspaceState.empty("analysis", "Analyse"));
        Stage[] stage = new Stage[1];
        WorkspaceShell[] shell = new WorkspaceShell[1];
        MarketExplorer[] explorer = new MarketExplorer[1];
        FxWorkspace[] workspace = new FxWorkspace[1];
        ConnectionController[] connection = new ConnectionController[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                var bus = new WorkspaceCommandBus(core, overview, ListingPreference.first(), watchlists, null, worker);
                workspace[0] = new FxWorkspace(core, bus);
                workspace[0].setOnFailure(message -> System.err.println("WORKSPACE FAILURE: " + message));
                var accountOverview = new AccountOverviewController(accounts, connection[0]);
                var context = new DesktopContext(workspace[0], overview, new LiveNews(List::of),
                        new ReadNewsArticle(id -> ""), watchlists, accountOverview, connection[0],
                        ListingPreference.first(), worker);
                explorer[0] = new MarketExplorer(context);
                shell[0] = new WorkspaceShell(workspace[0], explorer[0], new PanelFactory(context),
                        new AssistantPane(workspace[0]), new OrderPanel(context));
                stage[0] = new Stage();
                Scene scene = new Scene(shell[0], 1400, 860);
                Theme.LIGHT.apply(scene);
                stage[0].setScene(scene);
                stage[0].show();
                return null;
            });
            workspace[0].execute(new WorkspaceCommand.ApplyConfiguration(WorkspaceConfiguration.defaults().get(0))).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> shell[0].panels().openPanelCount() == 2);
            onFx(() -> { explorer[0].search("index"); return null; });
            awaitTrue(() -> {
                TableView<?> table = (TableView<?>) shell[0].lookup("#search-results");
                return table != null && table.getItems().size() == 2;
            });
            onFx(() -> { clickAction(shell[0], "📈", 1); return null; });
            assertTrue(subscribed.await(5, TimeUnit.SECONDS), "chart panel follows the selection");
            assertEquals(listing, requested.get());
            awaitTrue(() -> workspace[0].state().selection("A").map(s -> s.listing() != null).orElse(false));

            workspace[0].execute(new WorkspaceCommand.ShowOrderPanel(true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> {
                ComboBox<?> listings = (ComboBox<?>) shell[0].lookup("#order-listings");
                return listings != null && listing.equals(listings.getValue());
            });

            onFx(() -> { clickAction(shell[0], "☆", 1); return null; });
            awaitTrue(() -> Files.exists(home.resolve("watchlists.xml"))
                    && Files.readString(home.resolve("watchlists.xml")).contains("INDEX.IX"));
            workspace[0].execute(new WorkspaceCommand.SetExplorerMode(ExplorerMode.WATCHLIST)).get(5, TimeUnit.SECONDS);
            try {
                awaitTrue(() -> {
                    TableView<?> entries = (TableView<?>) shell[0].lookup("#watchlist-entries");
                    return entries != null && entries.getItems().size() == 1;
                });
            } catch (AssertionError failure) {
                String debug = onFx(() -> {
                    TableView<?> entries = (TableView<?>) shell[0].lookup("#watchlist-entries");
                    return "mode=" + workspace[0].state().explorerMode() + " explorerMode=" + explorer[0].mode()
                            + " table=" + (entries == null ? "null" : entries.getItems().size() + " items, scene=" + (entries.getScene() != null))
                            + " entries=" + watchlists.all().get(0).entries().size()
                            + " content=" + explorer[0].content().lookupAll("*").size();
                });
                fail(debug, failure);
            }
            onFx(() -> {
                UiPreview.write(shell[0], "workspace-light.png");
                Theme.DARK.apply(stage[0].getScene());
                shell[0].applyCss();
                shell[0].layout();
                UiPreview.write(shell[0], "workspace-dark.png");
                return null;
            });

            // Persist and reload the layout including the selection.
            JsonWorkspaceStore store = new JsonWorkspaceStore(home.resolve("workspaces.json"));
            WorkspaceConfiguration captured = onFx(() -> shell[0].capture());
            store.save(List.of(captured));
            WorkspaceConfiguration reloaded = store.load().get(0);
            assertEquals("analysis", reloaded.id());
            assertEquals("INDEX.IX", reloaded.selections().get("A").listingId());
            assertEquals(2, reloaded.panels().size());
            assertTrue(reloaded.orderPanelVisible());
        } finally {
            onFx(() -> {
                if (shell[0] != null) shell[0].closeAll();
                if (workspace[0] != null) workspace[0].close();
                if (connection[0] != null) connection[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            worker.shutdownNow();
            Platform.exit();
        }
    }

    private static void clickAction(Node root, String icon, int rowIndex) {
        Label action = root.lookupAll(".table-action").stream().map(Label.class::cast)
                .filter(label -> icon.equals(label.getText()))
                .filter(label -> label.getParent() instanceof TableCell<?, ?> cell && cell.getIndex() == rowIndex)
                .findFirst().orElseThrow();
        action.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, true, false, false, null));
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(50);
        }
        fail("Condition not met within timeout.");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(10, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException timeout) {
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                if (thread.getName().contains("JavaFX Application")) {
                    System.err.println("Blocked " + thread.getName());
                    for (StackTraceElement element : stack) System.err.println("  at " + element);
                }
            });
            throw timeout;
        }
    }
}
