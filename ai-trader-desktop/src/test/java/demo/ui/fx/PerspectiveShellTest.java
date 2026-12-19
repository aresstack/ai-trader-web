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
import com.aresstack.aitrader.application.workspace.WorkspaceState;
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
        Instrument index = new Instrument("INDEX", "Synthetic index", "IX", "", demo.ui.fx.informer.InformerFixtures.ISIN, "IDX123", null,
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
                onSnapshot.accept(new HistoricalDataSnapshot(value, request.period(), syntheticCandles(), null, null));
                return () -> { };
            }
        };
        com.aresstack.aitrader.domain.MarketDataSnapshot quote = new com.aresstack.aitrader.domain.MarketDataSnapshot(listing,
                "realtime", quote("25175.51"), quote("25170"), quote("25181"), java.util.Optional.of(new java.math.BigDecimal("24822.31")),
                java.util.Optional.of(new java.math.BigDecimal("24850")), java.util.Optional.of(new java.math.BigDecimal("25210")),
                java.util.Optional.of(new java.math.BigDecimal("24790")), java.util.Optional.of(new java.math.BigDecimal("31200000")),
                java.time.Instant.now());
        com.aresstack.aitrader.application.port.MarketDataPort marketData = new com.aresstack.aitrader.application.port.MarketDataPort() {
            @Override public com.aresstack.aitrader.domain.MarketDataSnapshot load(Listing value) { return quote; }
            @Override public Subscription subscribe(Listing value, Consumer<com.aresstack.aitrader.domain.MarketDataSnapshot> onSnapshot,
                                                    Consumer<Throwable> onError) {
                onSnapshot.accept(quote);
                return () -> { };
            }
        };
        List<com.aresstack.aitrader.domain.NewsHeadline> headlines = List.of(
                new com.aresstack.aitrader.domain.NewsHeadline("n1", java.time.Instant.now().minusSeconds(600),
                        "ROUNDUP/Aktien Frankfurt Schluss: Dax weiter erholt nach EZB-Signalen", "dpa-AFX", List.of("INDEX")),
                new com.aresstack.aitrader.domain.NewsHeadline("n2", java.time.Instant.now().minusSeconds(1500),
                        "Aktien Frankfurt Schluss: Dax weiter auf Erholungskurs", "dpa-AFX", List.of("INDEX")),
                new com.aresstack.aitrader.domain.NewsHeadline("n3", java.time.Instant.now().minusSeconds(4000),
                        "Europas Börsen legen zu: Zinshoffnungen stützen", "dpa-AFX", List.of()),
                new com.aresstack.aitrader.domain.NewsHeadline("n4", java.time.Instant.now().minusSeconds(9000),
                        "dpa-AFX Überblick: UNTERNEHMEN", "dpa-AFX", List.of()));
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return find(query).instruments(); }
            @Override public InstrumentSearchResult find(String query) {
                return query.equalsIgnoreCase("IDX123") ? InstrumentSearchResult.of(List.of(index))
                        : new InstrumentSearchResult(List.of(fund, index), 3, List.of("MISSING"), 0);
            }
        };
        MarketOverview overview = new MarketOverview(search,
                instrument -> instrument.equals(index) ? List.of(listing) : List.of(), history, marketData, () -> headlines);
        java.util.concurrent.atomic.AtomicBoolean connected = new java.util.concurrent.atomic.AtomicBoolean();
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
                // Collected Informer data as the index browser would find it after a run; the ports stay untouched.
                var indexStore = new demo.ui.fx.informer.JsonIndexDataStore(home.resolve("informer"));
                var dax = new com.aresstack.aitrader.domain.MarketIndex("DE0008469008", "DAX Performance-Index",
                        "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008", "Deutschland", 40, "20735",
                        java.util.List.of(new com.aresstack.aitrader.domain.MarketIndex.IndexFilter("region", "de", "Deutschland")));
                var mdax = new com.aresstack.aitrader.domain.MarketIndex("DE0008467416", "MDAX",
                        "https://www.comdirect.de/inf/indizes/werte/DE0008467416", "Deutschland", 50, null, java.util.List.of());
                indexStore.saveCatalog(new com.aresstack.aitrader.domain.IndexCatalog(java.time.Instant.now(), "Comdirect",
                        "https://www.comdirect.de/inf/maerkte/indizes.html", java.util.List.of(dax, mdax)));
                indexStore.appendComposition(new com.aresstack.aitrader.domain.IndexComposition(dax.isin(), dax.name(),
                        java.time.Instant.now(), com.aresstack.aitrader.domain.IndexComposition.Status.COMPLETE, 3,
                        java.util.List.of(new com.aresstack.aitrader.domain.IndexMember("DE0007164600", "SAP SE", "163500", "20735", ""),
                                new com.aresstack.aitrader.domain.IndexMember("DE0007236101", "Siemens", "1929749", "20735", ""),
                                new com.aresstack.aitrader.domain.IndexMember("DE0008404005", "Allianz", "1937897", "20735", "")),
                        "Comdirect", null));
                var indices = new com.aresstack.aitrader.application.IndexDirectory(
                        progress -> { throw new IllegalStateException("not collected in this test"); },
                        new com.aresstack.aitrader.application.port.IndexMembersPort() {
                            @Override public com.aresstack.aitrader.domain.IndexComposition collectMembers(com.aresstack.aitrader.domain.MarketIndex index) {
                                throw new IllegalStateException("not collected in this test");
                            }
                            @Override public com.aresstack.aitrader.domain.IndexComposition.Change compare(
                                    com.aresstack.aitrader.domain.IndexComposition from, com.aresstack.aitrader.domain.IndexComposition to) {
                                throw new IllegalStateException("not compared in this test");
                            }
                        }, indexStore);
                // Security information and finders from fixtures: the panels show them without any network.
                var context = new DesktopContext(overview, new LiveNews(() -> headlines), new ReadNewsArticle(id -> "Artikeltext"),
                        watchlists, accountOverview, connection[0], ListingPreference.first(), worker, indices,
                        demo.ui.fx.informer.InformerFixtures.securityInformation(home), demo.ui.fx.informer.InformerFixtures.derivativeFinder());
                host[0] = new PerspectiveHost(context, fx[0]);
                stage[0] = new Stage();
                new MainWindow(context, fx[0], host[0], () -> { }).show(stage[0]);
                return null;
            });
            assertEquals("market", fx[0].activeId(), "first template active on a fresh profile");
            onFx(() -> { connection[0].connect(); return null; });
            awaitTrue(() -> connection[0].state() == ConnectionController.State.CONNECTED);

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

            // One panel system: the news instance leaves its slot, floats in the centre, and docks again.
            awaitTrue(() -> stage[0].getScene().lookup("#news-table") != null);
            javafx.scene.Node newsNode = onFx(() -> stage[0].getScene().lookup("#news-table"));
            int railButtons = onFx(() -> stage[0].getScene().getRoot().lookupAll(".tool-button").size());
            fx[0].execute(new WorkspaceCommand.MoveTool(PerspectiveTemplates.NEWS,
                    com.aresstack.aitrader.application.workspace.ToolArrangement.CENTER, 0)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> host[0].active().panels().openPanelCount() == 2);
            assertEquals(railButtons - 1, onFx(() -> stage[0].getScene().getRoot().lookupAll(".tool-button").size()),
                    "a floating panel has no rail button");
            assertSame(newsNode, onFx(() -> stage[0].getScene().lookup("#news-table")), "same instance re-parented");
            Thread.sleep(300);
            onFx(() -> {
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-floating-news.png");
                return null;
            });
            fx[0].execute(new WorkspaceCommand.MoveTool(PerspectiveTemplates.NEWS, "RIGHT_BOTTOM", 0)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> host[0].active().panels().openPanelCount() == 1);
            assertSame(newsNode, onFx(() -> stage[0].getScene().lookup("#news-table")), "docking keeps the instance");
            assertEquals(railButtons, onFx(() -> stage[0].getScene().getRoot().lookupAll(".tool-button").size()));

            // Perspectives: create, rename, switch back; the arrangement is persisted.
            fx[0].execute(new WorkspaceCommand.CreatePerspective("Scalping", "trading")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "Scalping".equals(fx[0].active().state().name()));
            awaitTrue(() -> stage[0].getScene().getRoot().lookupAll(".perspective-tab").size() == 6);
            // Index browser from the integrated Informer collection, shown in its slot.
            fx[0].execute(new WorkspaceCommand.ShowTool("indices", true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> stage[0].getScene().lookup("#index-catalog") != null);
            onFx(() -> {
                TableView<?> catalog = (TableView<?>) stage[0].getScene().lookup("#index-catalog");
                catalog.getSelectionModel().select(0);
                return null;
            });
            awaitTrue(() -> {
                TableView<?> members = (TableView<?>) stage[0].getScene().lookup("#index-members");
                return members != null && members.getItems().size() == 3;
            });
            Thread.sleep(300);
            onFx(() -> {
                Theme.METAL.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-indices.png");
                return null;
            });
            fx[0].execute(new WorkspaceCommand.ShowTool("indices", false)).get(5, TimeUnit.SECONDS);

            // Analysis perspective: chart plus multi-timeframe panel follow the same selection.
            fx[0].execute(new WorkspaceCommand.ActivatePerspective("analysis")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "analysis".equals(fx[0].activeId()));
            fx[0].execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, index, listing)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> host[0].active().panels().openPanelCount() == 2);
            Thread.sleep(600);
            onFx(() -> {
                Theme.METAL.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-analysis.png");
                Theme.DARK.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-dark-analysis.png");
                return null;
            });
            // Company and analyst panels follow the same selection from their slot.
            fx[0].execute(new WorkspaceCommand.ShowTool("company", true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> stage[0].getScene().lookup("#company-balance") != null);
            onFx(() -> {
                ((javafx.scene.control.ToggleButton) stage[0].getScene().lookup("#company-balance")).setSelected(true);
                return null;
            });
            awaitTrue(() -> stage[0].getScene().lookup("#company-balance-table") != null);
            Thread.sleep(300);
            onFx(() -> {
                Theme.METAL.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-company.png");
                return null;
            });
            fx[0].execute(new WorkspaceCommand.ShowTool("analysts", true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> stage[0].getScene().lookup("#analyst-ratings") != null);
            Thread.sleep(300);
            onFx(() -> {
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-analysts.png");
                return null;
            });

            // Derivatives perspective: both finders take the selection as underlying; a search fills the table.
            fx[0].execute(new WorkspaceCommand.ActivatePerspective("derivatives")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "derivatives".equals(fx[0].activeId()));
            fx[0].execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, index, listing)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> stage[0].getScene().getRoot().lookupAll("#finder-search").size() == 2);
            awaitTrue(() -> stage[0].getScene().getRoot().lookupAll("#finder-underlying").stream()
                    .allMatch(node -> ((demo.ui.fx.ui.SearchField) node).getText().equals("BEISPIEL SE")));
            onFx(() -> {
                for (Node button : stage[0].getScene().getRoot().lookupAll("#finder-search")) ((javafx.scene.control.Button) button).fire();
                return null;
            });
            awaitTrue(() -> stage[0].getScene().getRoot().lookupAll("#finder-results").stream()
                    .allMatch(node -> ((TableView<?>) node).getItems().size() == 20)
                    && stage[0].getScene().getRoot().lookupAll("#finder-status").stream()
                    .allMatch(node -> ((Label) node).getText().contains("Treffern")));
            Thread.sleep(500);
            onFx(() -> {
                Theme.METAL.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-derivatives.png");
                Theme.DARK.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-dark-derivatives.png");
                return null;
            });

            fx[0].execute(new WorkspaceCommand.ActivatePerspective("market")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "market".equals(fx[0].activeId()));
            Thread.sleep(400);
            onFx(() -> {
                Theme.METAL.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal.png");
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

    private static java.util.Optional<com.aresstack.aitrader.domain.MarketDataSnapshot.Quote> quote(String price) {
        return java.util.Optional.of(new com.aresstack.aitrader.domain.MarketDataSnapshot.Quote(
                new java.math.BigDecimal(price), java.math.BigDecimal.ONE, java.time.Instant.now()));
    }

    private static List<com.aresstack.aitrader.domain.Candle> syntheticCandles() {
        java.util.Random random = new java.util.Random(7);
        List<com.aresstack.aitrader.domain.Candle> candles = new java.util.ArrayList<>();
        java.time.ZonedDateTime start = java.time.ZonedDateTime.now().minusDays(2).withHour(9).withMinute(0);
        double price = 24_900;
        for (int day = 0; day < 3; day++) {
            for (int i = 0; i < 102; i++) {
                double open = price;
                double close = open + random.nextGaussian() * 14 + 1.0;
                candles.add(new com.aresstack.aitrader.domain.Candle(start.plusDays(day).plusMinutes(5L * i).toInstant(),
                        java.math.BigDecimal.valueOf(open), java.math.BigDecimal.valueOf(Math.max(open, close) + random.nextDouble() * 8),
                        java.math.BigDecimal.valueOf(Math.min(open, close) - random.nextDouble() * 8), java.math.BigDecimal.valueOf(close),
                        java.math.BigDecimal.valueOf(200_000 + random.nextInt(1_500_000))));
                price = close;
            }
        }
        return candles;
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
