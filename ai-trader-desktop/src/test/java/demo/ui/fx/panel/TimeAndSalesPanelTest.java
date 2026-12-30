package demo.ui.fx.panel;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.application.timesales.TimeAndSales;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.TradeTick;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** The real panel with a synthetic tick stream: live rows, filter, late answers and listing change. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TimeAndSalesPanelTest {
    @TempDir Path home;

    /** One fake server stream per subscription; the test pushes complete lists into it. */
    private static final class Stream {
        final Listing listing;
        final TickHistoryRequest request;
        final Consumer<TickHistorySnapshot> onSnapshot;
        final Consumer<Throwable> onError;
        volatile boolean closed;

        Stream(Listing listing, TickHistoryRequest request, Consumer<TickHistorySnapshot> onSnapshot,
               Consumer<Throwable> onError) {
            this.listing = listing;
            this.request = request;
            this.onSnapshot = onSnapshot;
            this.onError = onError;
        }

        void push(TradeTick... ticks) {
            onSnapshot.accept(new TickHistorySnapshot(listing, request, List.of(ticks), 0, Instant.now()));
        }
    }

    @Test void showsLiveTradesFollowsSettingsAndDropsTheFormerListing() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Instrument instrument = new Instrument("SYN", "Synthetic AG", "", "EUR");
        Listing xetra = new Listing(new ListingId("SYN.XETRA"), "SYN", "XETRA", "Xetra", "EUR", null);
        Listing tradegate = new Listing(new ListingId("SYN.TGT"), "SYN", "TGT", "Tradegate", "EUR", null);
        List<Stream> streams = Collections.synchronizedList(new ArrayList<>());
        TickHistoryPort port = (listing, request, onSnapshot, onError) -> {
            Stream stream = new Stream(listing, request, onSnapshot, onError);
            streams.add(stream);
            return () -> stream.closed = true;
        };
        HistoricalDataPort history = (listing, request) -> { throw new UnsupportedOperationException(); };
        MarketDataPort marketData = listing -> { throw new UnsupportedOperationException(); };
        MarketOverview overview = new MarketOverview(query -> List.of(instrument),
                value -> List.of(xetra, tradegate), history, marketData, List::of);
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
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
        TimeAndSalesPanel[] panel = new TimeAndSalesPanel[1];
        Stage[] stage = new Stage[1];
        ConnectionController[] connection = new ConnectionController[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                var bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker);
                var fx = new FxPerspectives(perspectives, bus);
                var context = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""),
                        watchlists, new AccountOverviewController(accounts, connection[0]), connection[0],
                        ListingPreference.first(), worker, null, null, null, null, null, null, new TimeAndSales(port));
                // Unlinked: the panel keeps its venue locally and never moves another group.
                PanelState state = new PanelState("ts-1", PanelKind.TIME_AND_SALES, null, null, 0, 0, false);
                panel[0] = new TimeAndSalesPanel(state, context, fx.active());
                BorderPane frame = new BorderPane(panel[0].node());
                frame.setTop(new HBox(6, panel[0].headerControls().toArray(new javafx.scene.Node[0])));
                stage[0] = new Stage();
                stage[0].setScene(new Scene(frame, 520, 420));
                Theme.METAL.apply(stage[0].getScene());
                stage[0].show();
                panel[0].selectionChanged(new Selection(instrument, xetra));
                return null;
            });
            assertTrue(onFx(() -> panel[0].placeholderText()).startsWith("Umsätze gibt es, sobald du mit dem Broker verbunden bist"));
            assertTrue(streams.isEmpty(), "no subscription without connection");

            onFx(() -> { connection[0].connect(); return null; });
            awaitTrue(() -> streams.size() == 1);
            Stream first = streams.get(0);
            assertEquals(xetra, first.listing);
            assertEquals(TickHistoryRequest.DEFAULT_LIMIT, first.request.limit());
            awaitTrue(() -> panel[0].headerControls().get(2) instanceof javafx.scene.control.ComboBox<?> venues
                    && venues.getItems().size() == 2 && !venues.isDisable());

            first.push();
            awaitTrue(() -> panel[0].currentView() != null);
            assertTrue(onFx(() -> panel[0].placeholderText()).startsWith("Keine Umsätze im Zeitraum"));

            Instant t = Instant.now().minusSeconds(60);
            first.push(trade(t, "100", "10"), trade(t.plusSeconds(1), "101.5", "300"));
            awaitTrue(() -> panel[0].table().getItems().size() == 2);
            // A new, identical trade arrives with the next complete list and is not merged away.
            first.push(trade(t, "100", "10"), trade(t.plusSeconds(1), "101.5", "300"), trade(t.plusSeconds(1), "101.5", "300"));
            awaitTrue(() -> panel[0].table().getItems().size() == 3);
            TimeAndSalesView.Row newest = onFx(() -> panel[0].table().getItems().get(0));
            assertEquals(TimeAndSalesView.Direction.UNCHANGED, newest.direction());
            assertTrue(onFx(() -> panel[0].statusText()).startsWith("3 Umsätze"));

            // Minimum size re-projects the last list without a new subscription.
            onFx(() -> {
                panel[0].apply(new PanelState("ts-1", PanelKind.TIME_AND_SALES, null,
                        new PanelSettings.TimeAndSalesSettings(TimeAndSalesWindow.TODAY, new BigDecimal("100")), 0, 0, false));
                return null;
            });
            awaitTrue(() -> panel[0].table().getItems().size() == 2);
            assertEquals(1, streams.size());
            onFx(() -> {
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "time-and-sales.png");
                return null;
            });

            // Changing the window ends the old stream and requests the new range.
            onFx(() -> {
                panel[0].apply(new PanelState("ts-1", PanelKind.TIME_AND_SALES, null,
                        new PanelSettings.TimeAndSalesSettings(TimeAndSalesWindow.TEN_MINUTES, new BigDecimal("100")), 0, 0, false));
                return null;
            });
            awaitTrue(() -> streams.size() == 2 && first.closed);
            Stream second = streams.get(1);
            assertTrue(second.request.start().isAfter(first.request.start()));

            // Listing change: the former stream is closed and its late answer is ignored.
            onFx(() -> { panel[0].selectionChanged(new Selection(instrument, tradegate)); return null; });
            awaitTrue(() -> streams.size() == 3 && second.closed);
            second.push(trade(t, "1", "1000"));
            Stream third = streams.get(2);
            assertEquals(tradegate, third.listing);
            third.push(trade(t, "99", "200"));
            awaitTrue(() -> panel[0].currentView() != null && panel[0].currentView().listing().equals(tradegate));
            Thread.sleep(200);
            assertEquals(0, new BigDecimal("99").compareTo(onFx(() -> panel[0].table().getItems().get(0).price())));

            // A failure keeps the last list but marks it as outdated.
            third.onError.accept(new IllegalStateException("Verbindung verloren"));
            awaitTrue(() -> panel[0].noticeText().contains("veraltet"));
            assertEquals(1, onFx(() -> panel[0].table().getItems().size()));
            // Filtering the outdated list keeps the warning; a disconnect keeps the list as well.
            onFx(() -> {
                panel[0].apply(new PanelState("ts-1", PanelKind.TIME_AND_SALES, null,
                        new PanelSettings.TimeAndSalesSettings(TimeAndSalesWindow.TEN_MINUTES, BigDecimal.ZERO), 0, 0, false));
                return null;
            });
            assertTrue(onFx(() -> panel[0].noticeText()).contains("veraltet"));
            onFx(() -> { connection[0].disconnect(); return null; });
            awaitTrue(() -> connection[0].state() == ConnectionController.State.DISCONNECTED);
            assertEquals(1, onFx(() -> panel[0].table().getItems().size()));
            assertTrue(onFx(() -> panel[0].noticeText()).contains("veraltet"));
            assertEquals(3, streams.size(), "no new subscription while disconnected");

            onFx(() -> { panel[0].close(); return null; });
            awaitTrue(() -> third.closed);
        } finally {
            onFx(() -> { if (stage[0] != null) stage[0].close(); return null; });
            worker.shutdownNow();
        }
    }

    private static TradeTick trade(Instant time, String price, String size) {
        return new TradeTick(time, new BigDecimal(price), new BigDecimal(size));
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
        return task.get(10, TimeUnit.SECONDS);
    }
}
