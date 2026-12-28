package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.shell.PanelRegistry;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The star in the header of a chart window: an instrument opened from the search goes into the
 * watchlist with one click and out again with the next, the star is filled exactly while it is
 * in there, and the window menu and the right-click menu offer the same step.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WatchlistStarTest {
    @TempDir Path home;

    private final Instrument sap = new Instrument("SAP", "SAP SE", "", "EUR", "DE0007164600", "716460", null, List.of("ETR", "FRA"));
    private final Listing sapEtr = new Listing(new ListingId("SAP.ETR"), "SAP", "ETR", "Xetra", "EUR", null);
    private final Listing sapFra = new Listing(new ListingId("SAP.FRA"), "SAP", "FRA", "Frankfurt", "EUR", null);

    @Test void starAddsTheChartInstrumentToTheWatchlistAndTakesItOutAgain() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                return () -> { };
            }
        };
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing value, HistoryRequest request) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing value, HistoryRequest request,
                                                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                onSnapshot.accept(new HistoricalDataSnapshot(value, request.period(), List.of(), null, null));
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(sap), instrument -> List.of(sapEtr, sapFra),
                history, marketData, List::of);
        List<Watchlist> stored = new ArrayList<>();
        Watchlists watchlists = new Watchlists(new WatchlistStore() {
            @Override public synchronized List<Watchlist> load() { return List.copyOf(stored); }
            @Override public synchronized void save(List<Watchlist> lists) { stored.clear(); stored.addAll(lists); }
        });
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
        };
        ExecutorService worker = Executors.newCachedThreadPool();
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        ListingPreference xetra = (instrument, listings) -> listings.stream().filter(l -> l.exchangeId().equals("ETR")).findFirst();
        WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, overview, xetra, watchlists, null, worker);
        ConnectionController[] connection = new ConnectionController[1];
        FxWorkspace[] workspace = new FxWorkspace[1];
        PanelRegistry[] registry = new PanelRegistry[1];
        PanelHost[] host = new PanelHost[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                connection[0].connect();
                return null;
            });
            awaitTrue(() -> connection[0].state() == ConnectionController.State.CONNECTED);
            onFx(() -> {
                DesktopContext context = new DesktopContext(overview, null, null, watchlists, null, connection[0], xetra, worker);
                workspace[0] = new FxWorkspace(perspectives.active(), bus);
                registry[0] = new PanelRegistry(workspace[0], new PanelFactory(context));
                host[0] = new PanelHost(workspace[0], registry[0]);
                stage[0] = new Stage();
                Scene scene = new Scene(host[0], 1000, 640);
                Theme.DARK.apply(scene);
                stage[0].setScene(scene);
                stage[0].show();
                return null;
            });
            // What the search does on Enter: a new chart window for the hit.
            String chart = bus.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, sap, null))
                    .get(5, TimeUnit.SECONDS).reference();
            awaitTrue(() -> host[0].panelNode(chart) != null && host[0].widget(chart).lookup("#instrument-star-" + chart) != null);
            IconButton star = (IconButton) onFx(() -> host[0].widget(chart).lookup("#instrument-star-" + chart));
            WatchlistStar model = ((InstrumentPanelFrame) registry[0].existing(chart).orElseThrow()).star();
            awaitTrue(() -> !star.isDisable());
            assertFalse(onFx(model::contained), "a hit from the search is not in the watchlist yet");
            assertFalse(star.getStyleClass().contains(WatchlistStar.ON_CLASS));
            assertEquals("Zu „Meine Watchlist“ hinzufügen", onFx(() -> star.getTooltip().getText()));
            picture(stage[0], "watchlist-star-off-dark.png");

            onFx(() -> { star.fire(); return null; });
            awaitTrue(() -> star.getStyleClass().contains(WatchlistStar.ON_CLASS));
            assertEquals(List.of("SAP.ETR"), listingIds(watchlists));
            assertEquals("DE0007164600", watchlists.all().get(0).entries().get(0).isin(), "master data travels along");
            assertEquals("Aus „Meine Watchlist“ entfernen", onFx(() -> star.getTooltip().getText()));
            onFx(() -> { stage[0].getScene().getRoot().applyCss(); return null; });
            SVGPath shape = (SVGPath) onFx(() -> star.lookup(".icon"));
            assertNotNull(onFx(shape::getFill), "the star is filled while the instrument is in the watchlist");
            picture(stage[0], "watchlist-star-on-dark.png");

            // The window menu and the right-click menu word the same step for the current state.
            MenuItem item = onFx(model::menuItem);
            assertEquals("Aus „Meine Watchlist“ entfernen", item.getText());
            onFx(() -> { item.fire(); return null; });
            awaitTrue(() -> !star.getStyleClass().contains(WatchlistStar.ON_CLASS));
            assertEquals(List.of(), listingIds(watchlists));

            // Added elsewhere with another venue, e.g. from the watchlist window: the star follows.
            bus.execute(new WorkspaceCommand.AddToWatchlist(null, "SAP SE", sapFra)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> star.getStyleClass().contains(WatchlistStar.ON_CLASS));
            onFx(() -> { star.fire(); return null; });
            awaitTrue(() -> !star.getStyleClass().contains(WatchlistStar.ON_CLASS));
            assertEquals(List.of(), listingIds(watchlists));

            // The chart switched its venue itself: the star adds the venue shown now, not the first one.
            String group = onFx(() -> workspace[0].state().panel(chart).orElseThrow().selectionGroup());
            bus.execute(new WorkspaceCommand.SelectListing(group, sapFra, null, chart)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> workspace[0].selection(group).map(current -> sapFra.equals(current.listing())).orElse(false));
            onFx(() -> { star.fire(); return null; });
            awaitTrue(() -> star.getStyleClass().contains(WatchlistStar.ON_CLASS));
            assertEquals(List.of("SAP.FRA"), listingIds(watchlists));
        } finally {
            onFx(() -> {
                if (host[0] != null) host[0].closeAll();
                if (registry[0] != null) registry[0].close();
                if (stage[0] != null) stage[0].close();
                if (connection[0] != null) connection[0].close();
                return null;
            });
            perspectives.close();
            worker.shutdownNow();
            Platform.exit();
        }
    }

    private static List<String> listingIds(Watchlists watchlists) {
        return watchlists.all().get(0).entries().stream().map(entry -> entry.listing().id().value()).toList();
    }

    private static void picture(Stage stage, String name) throws Exception {
        onFx(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            UiPreview.write(stage.getScene().getRoot(), name);
            return null;
        });
    }

    private static void awaitTrue(java.util.concurrent.Callable<Boolean> condition) throws Exception {
        for (int i = 0; i < 150; i++) {
            if (onFx(condition)) return;
            Thread.sleep(40);
        }
        fail("Condition not met within timeout.");
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        if (Platform.isFxApplicationThread()) return operation.call();
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
