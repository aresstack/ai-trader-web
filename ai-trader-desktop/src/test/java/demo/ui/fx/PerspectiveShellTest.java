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
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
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

/** The real main window with synthetic ports: global search → chart, order tool, watchlist, perspectives, persistence. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PerspectiveShellTest {
    @TempDir Path home;

    @Test void globalSearchDrivesChartOrderWatchlistAndPerspectivesPersist() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Instrument fund = new Instrument("FIRST", "Synthetic fund", "", "");
        Instrument index = new Instrument("INDEX", "Synthetic index", "IX", "", "", "IDX123", null,
                List.of("IX"), "SIX", "Index");
        Listing listing = new Listing(new ListingId("INDEX.IX"), "INDEX", "IX", "Index exchange", "EUR", null);
        CountDownLatch subscribed = new CountDownLatch(1);
        AtomicReference<Listing> requested = new AtomicReference<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing value, HistoryRequest request) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing value, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                requested.set(value);
                subscribed.countDown();
                return () -> { };
            }
        };
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return find(query).instruments(); }
            @Override public InstrumentSearchResult find(String query) {
                return query.equalsIgnoreCase("IDX123") ? InstrumentSearchResult.of(List.of(index))
                        : new InstrumentSearchResult(List.of(fund, index), 3, List.of("MISSING"), 0);
            }
        };
        MarketOverview overview = new MarketOverview(search,
                instrument -> instrument.equals(index) ? List.of(listing) : List.of(), history, value -> null, List::of);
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
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        Stage[] stage = new Stage[1];
        PerspectiveHost[] host = new PerspectiveHost[1];
        FxPerspectives[] fx = new FxPerspectives[1];
        ConnectionController[] connection = new ConnectionController[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                var bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker);
                fx[0] = new FxPerspectives(perspectives, bus);
                var accountOverview = new AccountOverviewController(accounts, connection[0]);
                var context = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""),
                        watchlists, accountOverview, connection[0], ListingPreference.first(), worker);
                host[0] = new PerspectiveHost(context, fx[0]);
                stage[0] = new Stage();
                new MainWindow(context, fx[0], host[0], () -> { }).show(stage[0]);
                return null;
            });
            assertEquals("market", fx[0].activeId(), "first template active on a fresh profile");

            // Result first: an exact WKN typed into the global search opens the chart directly.
            onFx(() -> {
                TextField field = (TextField) stage[0].getScene().lookup("#global-search");
                field.requestFocus();
                field.setText("IDX123");
                field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                return null;
            });
            assertTrue(subscribed.await(5, TimeUnit.SECONDS), "chart subscribes for the selected listing");
            assertEquals(listing, requested.get());

            // Order tool follows the selection once shown.
            fx[0].execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> {
                ComboBox<?> listings = (ComboBox<?>) stage[0].getScene().lookup("#order-listings");
                return listings != null && listing.equals(listings.getValue());
            });

            // Search tool: ☆ adds to the watchlist; the watchlist tool shows the entry.
            fx[0].execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.SEARCH, true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> stage[0].getScene().lookup("#search-results") != null);
            onFx(() -> {
                TextField query = (TextField) stage[0].getScene().lookup("#search-query");
                query.setText("index");
                query.fireEvent(new javafx.event.ActionEvent());
                return null;
            });
            awaitTrue(() -> ((TableView<?>) stage[0].getScene().lookup("#search-results")).getItems().size() == 2);
            onFx(() -> { clickAction(stage[0].getScene().getRoot(), "☆", 1); return null; });
            awaitTrue(() -> Files.exists(home.resolve("watchlists.xml"))
                    && Files.readString(home.resolve("watchlists.xml")).contains("INDEX.IX"));
            fx[0].execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.WATCHLIST, true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> {
                TableView<?> entries = (TableView<?>) stage[0].getScene().lookup("#watchlist-entries");
                return entries != null && entries.getItems().size() == 1;
            });

            // Perspectives: create, rename, switch back; the arrangement is persisted.
            fx[0].execute(new WorkspaceCommand.CreatePerspective("Scalping", "trading")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "Scalping".equals(fx[0].active().state().name()));
            awaitTrue(() -> stage[0].getScene().getRoot().lookupAll(".perspective-tab").size() == 5);
            fx[0].execute(new WorkspaceCommand.ActivatePerspective("market")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "market".equals(fx[0].activeId()));
            onFx(() -> {
                UiPreview.write(stage[0].getScene().getRoot(), "app-light.png");
                Theme.DARK.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-dark.png");
                return null;
            });
            perspectives.saveNow();
            String json = Files.readString(home.resolve("perspectives.json"));
            assertTrue(json.contains("\"activeId\" : \"market\""), json);
            assertTrue(json.contains("Scalping"), json);
            assertTrue(json.contains("INDEX.IX"), "selection of the market perspective is persisted");
        } finally {
            onFx(() -> {
                if (host[0] != null) host[0].close();
                if (fx[0] != null) fx[0].close();
                if (connection[0] != null) connection[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            perspectives.close();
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
