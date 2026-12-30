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
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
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
        Listing usListing = new Listing(new ListingId("INDEX.NY"), "INDEX", "NY", "New York", "USD", null);
        CountDownLatch subscribed = new CountDownLatch(1);
        AtomicReference<Listing> requested = new AtomicReference<>();
        java.util.Set<Listing> everRequested = java.util.concurrent.ConcurrentHashMap.newKeySet();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing value, HistoryRequest request) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing value, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                requested.set(value);
                everRequested.add(value);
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
                onSnapshot.accept(value.equals(listing) ? quote : new com.aresstack.aitrader.domain.MarketDataSnapshot(value,
                        "delayed", quote("29010"), quote("29000"), quote("29030"), java.util.Optional.empty(),
                        java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                        java.util.Optional.empty(), java.time.Instant.now()));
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
                instrument -> instrument.equals(index) ? List.of(listing, usListing) : List.of(), history, marketData, () -> headlines);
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
                context.research().provide(com.aresstack.aitrader.application.news.story.NewsDesk.class, demo.ui.fx.research.news.NewsDesks.of(context.news()));
                host[0] = new PerspectiveHost(context, fx[0]);
                stage[0] = new Stage();
                // Where the window was last time; the screen of this test still shows that place.
                new demo.ui.fx.workspace.JsonWindowPlacementStore(home.resolve("window.json"))
                        .save(new demo.ui.fx.window.WindowPlacement(150, 60, 1500, 900, false));
                new MainWindow(context, fx[0], host[0], () -> { }).rememberPlacement(home.resolve("window.json")).show(stage[0]);
                return null;
            });
            assertEquals(List.of(150.0, 60.0, 1500.0, 900.0), onFx(() -> List.of(stage[0].getX(), stage[0].getY(),
                    stage[0].getWidth(), stage[0].getHeight())), "the main window starts where it was last time");
            assertEquals(PerspectiveTemplates.TODAY_ID, fx[0].activeId(), "first template active on a fresh profile");
            // The start page has a test of its own; here begins the work with charts and lists.
            fx[0].execute(new WorkspaceCommand.ActivatePerspective("market")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "market".equals(fx[0].activeId()));
            // On Windows with the preview flag the stage is a standard window for Snap and FancyZones, unchanged in size.
            if (demo.ui.fx.window.NativeWindows.available()) {
                long hwnd = onFx(() -> demo.ui.fx.window.NativeWindows.handle(stage[0]).orElse(0L));
                assertNotEquals(0L, hwnd, "the main window is attached to its native window");
                var support = com.aresstack.aitrader.adapter.windows.WindowsNativeWindows.detect();
                assertNotEquals(0L, support.style(hwnd) & 0x00040000L, "sizing frame style set");
                assertArrayEquals(support.windowRect(hwnd), support.clientRect(hwnd), "no frame is visible");
                double width = onFx(() -> stage[0].getWidth());
                assertEquals(Math.round(width * onFx(() -> stage[0].getOutputScaleX())), support.windowRect(hwnd)[2] - support.windowRect(hwnd)[0], 2,
                        "the stage keeps its size");
                assertEquals("AiTrader", onFx(() -> stage[0].getTitle()), "the title is back after the lookup");
            } else {
                System.out.println("Native window integration off here: " + demo.ui.fx.window.NativeWindows.unavailableReason());
            }
            onFx(() -> { connection[0].connect(); return null; });
            awaitTrue(() -> connection[0].state() == ConnectionController.State.CONNECTED);

            // Result first: an exact WKN typed into the global search opens a new, independent chart directly.
            int chartsBefore = (int) fx[0].active().state().panels().stream()
                    .filter(panel -> panel.kind() == PanelKind.CHART).count();
            onFx(() -> {
                TextField field = (TextField) stage[0].getScene().lookup("#global-search");
                field.requestFocus();
                field.setText("IDX123");
                field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                return null;
            });
            assertTrue(subscribed.await(5, TimeUnit.SECONDS), "chart subscribes for the selected listing");
            assertEquals(listing, requested.get());
            awaitTrue(() -> fx[0].active().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).count()
                    == chartsBefore + 1);
            String searchChart = fx[0].active().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                    .reduce((a, b) -> b).orElseThrow().panelId();
            assertFalse(fx[0].active().state().panel(searchChart).orElseThrow().linked(), "no link presupposed");
            assertTrue(fx[0].active().selection(WorkspaceState.DEFAULT_GROUP).isEmpty(),
                    "opening a chart changes no other window");
            // The new chart offers every venue of the instrument, the found one preselected.
            awaitTrue(() -> {
                ComboBox<?> venues = (ComboBox<?>) host[0].active().panels().panelNode(searchChart).lookup("#chart-listings");
                return venues != null && venues.getItems().size() == 2 && listing.equals(venues.getValue());
            });

            // The order tool follows group A, e.g. after a click on a watchlist entry.
            fx[0].execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, index, listing)).get(5, TimeUnit.SECONDS);
            fx[0].execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> {
                ComboBox<?> listings = (ComboBox<?>) stage[0].getScene().lookup("#order-listings");
                return listings != null && listing.equals(listings.getValue());
            });
            // The chart's venue is only a preselection: the ticket offers every venue and a
            // change there leaves chart and workspace selection alone.
            awaitTrue(() -> ((ComboBox<?>) stage[0].getScene().lookup("#order-listings")).getItems().size() == 2);
            onFx(() -> {
                @SuppressWarnings("unchecked")
                ComboBox<Listing> orderListings = (ComboBox<Listing>) stage[0].getScene().lookup("#order-listings");
                orderListings.setValue(usListing);
                return null;
            });
            Thread.sleep(300);
            assertEquals(listing, fx[0].active().selection(com.aresstack.aitrader.application.workspace.WorkspaceState.DEFAULT_GROUP)
                    .orElseThrow().listing(), "order venue does not change the workspace selection");
            assertEquals(listing, onFx(() -> ((ComboBox<?>) host[0].active().panels().panelNode(searchChart)
                            .lookup("#chart-listings")).getValue()), "chart keeps its venue");
            assertEquals(usListing, onFx(() -> ((ComboBox<?>) stage[0].getScene().lookup("#order-listings")).getValue()));

            // Search tool: the star adds to the watchlist; the watchlist tool shows the entry.
            fx[0].execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.SEARCH, true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> stage[0].getScene().lookup("#search-results") != null);
            onFx(() -> {
                TextField query = (TextField) stage[0].getScene().lookup("#search-query");
                query.setText("index");
                query.fireEvent(new javafx.event.ActionEvent());
                return null;
            });
            awaitTrue(() -> ((TableView<?>) stage[0].getScene().lookup("#search-results")).getItems().size() == 2);
            // Items arrive before their cells are laid out; wait for the row's action to exist.
            awaitTrue(() -> {
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                return star(stage[0].getScene().getRoot(), 1).isPresent();
            });
            onFx(() -> { star(stage[0].getScene().getRoot(), 1).orElseThrow().fire(); return null; });
            awaitTrue(() -> Files.exists(home.resolve("watchlists.xml"))
                    && Files.readString(home.resolve("watchlists.xml")).contains("INDEX.IX"));
            fx[0].execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.WATCHLIST, true)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> {
                javafx.scene.control.ListView<?> entries =
                        (javafx.scene.control.ListView<?>) stage[0].getScene().lookup("#watchlist-lines");
                return entries != null && entries.getItems().size() == 1;
            });

            // One panel system: the news instance leaves its slot, floats in the centre, and docks again.
            awaitTrue(() -> stage[0].getScene().lookup("#news-list") != null);
            javafx.scene.Node newsNode = onFx(() -> stage[0].getScene().lookup("#news-list"));
            int railButtons = onFx(() -> stage[0].getScene().getRoot().lookupAll(".tool-button").size());
            fx[0].execute(new WorkspaceCommand.MoveTool(PerspectiveTemplates.NEWS,
                    com.aresstack.aitrader.application.workspace.ToolArrangement.CENTER, 0)).get(5, TimeUnit.SECONDS);
            // The market overview starts with the quote and the calendar in the centre (its chart has no instrument
            // here and is not opened), plus the chart from the search; the news window joins them.
            awaitTrue(() -> host[0].active().panels().openPanelCount() == 4);
            assertEquals(railButtons - 1, onFx(() -> stage[0].getScene().getRoot().lookupAll(".tool-button").size()),
                    "a floating panel has no rail button");
            assertSame(newsNode, onFx(() -> stage[0].getScene().lookup("#news-list")), "same instance re-parented");
            Thread.sleep(300);
            onFx(() -> {
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-floating-news.png");
                return null;
            });
            fx[0].execute(new WorkspaceCommand.MoveTool(PerspectiveTemplates.NEWS, "RIGHT_BOTTOM", 0)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> host[0].active().panels().openPanelCount() == 3);
            assertSame(newsNode, onFx(() -> stage[0].getScene().lookup("#news-list")), "docking keeps the instance");
            assertEquals(railButtons, onFx(() -> stage[0].getScene().getRoot().lookupAll(".tool-button").size()));

            // Minimize: two chart windows park in the middle of the status bar and come back unchanged.
            javafx.scene.layout.Region statusBar = onFx(() -> (javafx.scene.layout.Region) stage[0].getScene().lookup(".status-bar"));
            double statusHeight = onFx(statusBar::getHeight);
            assertTrue(onFx(() -> stage[0].getScene().lookup("#window-taskbar")) instanceof javafx.scene.layout.Pane);
            // The task bar lists every free-floating window of the perspective; none of them is minimized yet.
            int floating = host[0].active().panels().openPanelCount();
            assertEquals(floating, onFx(() -> stage[0].getScene().getRoot().lookupAll(".taskbar-window").size()), "one icon per window");
            assertEquals(0, onFx(() -> taskbarIcons(stage[0].getScene().getRoot(), "minimized").size()), "nothing minimized yet");
            String first = fx[0].execute(new WorkspaceCommand.OpenPanel(
                    com.aresstack.aitrader.application.workspace.PanelKind.CHART, "A", null, false)).get(5, TimeUnit.SECONDS).reference();
            String second = fx[0].execute(new WorkspaceCommand.OpenPanel(
                    com.aresstack.aitrader.application.workspace.PanelKind.CHART, "B", null, false)).get(5, TimeUnit.SECONDS).reference();
            awaitTrue(() -> host[0].active().panels().widget(first) != null && host[0].active().panels().widget(second) != null);
            fx[0].execute(new WorkspaceCommand.MovePanel(first,
                    new com.aresstack.aitrader.application.workspace.PanelBounds(40, 30, 520, 320))).get(5, TimeUnit.SECONDS);
            demo.ui.fx.window.DockWidget firstWidget = onFx(() -> host[0].active().panels().widget(first));
            javafx.scene.Node firstNode = onFx(() -> host[0].active().panels().panelNode(first));

            // Snap zones: during a title-bar drag the second mouse button toggles the grid. It stays after that
            // button is released, a second click hides it, a third shows it again; dropping with it shown snaps.
            javafx.scene.Node header = onFx(() -> firstWidget.lookup(".panel-header"));
            assertNotNull(header, "the widget's title bar");
            double areaWidth = onFx(() -> host[0].active().panels().getWidth());
            double areaHeight = onFx(() -> host[0].active().panels().getHeight());
            javafx.geometry.Point2D start = onFx(() -> header.localToScene(60, 10));
            javafx.geometry.Point2D target = onFx(() -> host[0].active().panels().localToScene(areaWidth * 0.75, areaHeight * 0.75));
            // Far enough from the other windows' edges that none of them pulls the dragged window to itself.
            javafx.geometry.Point2D moved = start.add(180, 20);
            onFx(() -> {
                header.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, start, true, false));
                header.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, moved, true, false));
                header.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, moved, MouseButton.SECONDARY, true, true));
                header.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, moved, MouseButton.SECONDARY, true, false));
                return null;
            });
            javafx.scene.Node overlay = onFx(() -> host[0].active().panels().lookup(".snap-overlay"));
            assertTrue(onFx(overlay::isVisible), "the zones stay after the second button is released");
            assertEquals(4, onFx(() -> overlay.lookupAll(".snap-zone").size()), "two by two by default");
            assertEquals(40 + 180, onFx(firstWidget::getLayoutX), 1, "the drag goes on where it was");
            // The grid keeps its size over any number of layout passes and pointer moves.
            javafx.scene.Node firstZone = onFx(() -> overlay.lookupAll(".snap-zone").iterator().next().getParent());
            double[] before = onFx(() -> bounds(firstZone));
            onFx(() -> {
                for (int i = 0; i < 6; i++) {
                    header.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, moved.add(i, i), true, false));
                    stage[0].getScene().getRoot().applyCss();
                    stage[0].getScene().getRoot().layout();
                }
                return null;
            });
            assertArrayEquals(before, onFx(() -> bounds(firstZone)), 0.01, "the grid does not grow");
            assertEquals(areaWidth / 2, before[2], 1, "a zone is half the area: no gap by default");
            // Second click hides the grid without ending the drag, the third shows it again.
            onFx(() -> {
                header.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, moved, MouseButton.SECONDARY, true, true));
                header.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, moved, MouseButton.SECONDARY, true, false));
                return null;
            });
            assertFalse(onFx(overlay::isVisible), "the second click hides the zones");
            onFx(() -> {
                header.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, moved.add(5, 5), true, false));
                header.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, moved.add(5, 5), MouseButton.SECONDARY, true, true));
                header.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, moved.add(5, 5), MouseButton.SECONDARY, true, false));
                header.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, target, true, false));
                return null;
            });
            assertTrue(onFx(overlay::isVisible), "the third click shows them again");
            assertEquals(1, onFx(() -> overlay.lookupAll(".active").size()), "the target zone is highlighted");
            onFx(() -> {
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-snap-zones.png");
                header.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, target, false, false));
                return null;
            });
            awaitTrue(() -> {
                var bounds = fx[0].active().state().panel(first).orElseThrow().bounds();
                return bounds != null && Math.abs(bounds.x() - areaWidth / 2) < 1 && Math.abs(bounds.y() - areaHeight / 2) < 1
                        && Math.abs(bounds.width() - areaWidth / 2) < 1 && Math.abs(bounds.height() - areaHeight / 2) < 1;
            });
            assertFalse(onFx(overlay::isVisible), "the zones vanish after the drop");
            fx[0].execute(new WorkspaceCommand.MovePanel(first,
                    new com.aresstack.aitrader.application.workspace.PanelBounds(40, 30, 520, 320))).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> Math.abs(firstWidget.getLayoutX() - 40) < 1);
            awaitTrue(() -> Math.abs(firstWidget.getLayoutX() - 40) < 0.5);
            // Window states: exactly one window is active; one hidden behind another is marked covered, not lost.
            awaitTrue(() -> taskbarIcons(stage[0].getScene().getRoot(), "active").size() == 1);
            fx[0].execute(new WorkspaceCommand.MovePanel(second,
                    new com.aresstack.aitrader.application.workspace.PanelBounds(40, 30, 520, 320))).get(5, TimeUnit.SECONDS);
            fx[0].execute(new WorkspaceCommand.FocusPanel(second)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> taskbarIcons(stage[0].getScene().getRoot(), "covered").contains(stage[0].getScene().lookup("#taskbar-" + first)));
            assertTrue(onFx(() -> taskbarIcons(stage[0].getScene().getRoot(), "active").contains(stage[0].getScene().lookup("#taskbar-" + second))),
                    "the window on top is the active one");
            assertTrue(onFx(() -> ((javafx.scene.control.Button) stage[0].getScene().lookup("#taskbar-" + first)).getTooltip().getText())
                    .endsWith("Verdeckt"), "the tooltip names the state");
            fx[0].execute(new WorkspaceCommand.MovePanel(second,
                    new com.aresstack.aitrader.application.workspace.PanelBounds(570, 360, 200, 150))).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> !taskbarIcons(stage[0].getScene().getRoot(), "covered").contains(stage[0].getScene().lookup("#taskbar-" + first)),
                    () -> taskbarReport(stage[0].getScene().getRoot(), host[0].active().panels()));
            System.out.println(onFx(() -> taskbarReport(stage[0].getScene().getRoot(), host[0].active().panels())));
            onFx(() -> {
                ((javafx.scene.control.Button) firstWidget.lookup("#window-minimize")).fire();
                ((javafx.scene.control.Button) host[0].active().panels().widget(second).lookup("#window-minimize")).fire();
                return null;
            });
            awaitTrue(() -> taskbarIcons(stage[0].getScene().getRoot(), "minimized").size() == 2);
            assertNull(onFx(firstWidget::getParent), "a minimized window leaves the work area");
            assertTrue(fx[0].active().state().panel(first).orElseThrow().minimized());
            String firstTip = onFx(() -> ((javafx.scene.control.Button) stage[0].getScene().lookup("#taskbar-" + first)).getTooltip().getText());
            String secondTip = onFx(() -> ((javafx.scene.control.Button) stage[0].getScene().lookup("#taskbar-" + second)).getTooltip().getText());
            assertNotEquals(firstTip, secondTip, "several charts stay distinguishable: " + firstTip);
            assertTrue(firstTip.endsWith("Minimiert"), firstTip);
            onFx(() -> { stage[0].getScene().getRoot().applyCss(); stage[0].getScene().getRoot().layout(); return null; });
            assertEquals(statusHeight, onFx(statusBar::getHeight), 0.5, "the icons need no extra height");
            for (String id : List.of("#status-account", "#status-position-value", "#status-cash")) {
                assertTrue(onFx(() -> stage[0].getScene().lookup(id).isVisible()), id);
            }
            Thread.sleep(300);
            onFx(() -> {
                for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
                    theme.apply(stage[0].getScene());
                    stage[0].getScene().getRoot().applyCss();
                    stage[0].getScene().getRoot().layout();
                    javafx.scene.Node bar = stage[0].getScene().lookup(".status-bar");
                    assertEquals(2, taskbarIcons(bar, "minimized").size(), theme.name());
                    UiPreview.write(stage[0].getScene().getRoot(), "app-" + theme.name().toLowerCase() + "-minimized.png");
                }
                Theme.METAL.apply(stage[0].getScene());
                return null;
            });
            // The bar follows the active perspective; the one in the background leaves the window and comes back as it was.
            demo.ui.fx.shell.PerspectiveView left = onFx(() -> host[0].active());
            fx[0].execute(new WorkspaceCommand.ActivatePerspective("analysis")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> taskbarIcons(stage[0].getScene().getRoot(), "minimized").isEmpty());
            assertNull(onFx(left::getScene), "a perspective nobody sees costs nothing");
            assertSame(stage[0].getScene(), onFx(() -> host[0].active().getScene()));
            fx[0].execute(new WorkspaceCommand.ActivatePerspective("market")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> taskbarIcons(stage[0].getScene().getRoot(), "minimized").size() == 2);
            assertSame(left, onFx(() -> host[0].active()), "nothing is built a second time");
            assertSame(stage[0].getScene(), onFx(left::getScene));
            perspectives.saveNow();
            assertTrue(Files.readString(home.resolve("perspectives.json")).contains("\"minimized\" : true"),
                    "the minimized state is stored per perspective");
            // A click restores the same instance in its previous frame.
            onFx(() -> { ((javafx.scene.control.Button) stage[0].getScene().lookup("#taskbar-" + first)).fire(); return null; });
            awaitTrue(() -> firstWidget.getParent() != null);
            assertSame(firstWidget, onFx(() -> host[0].active().panels().widget(first)));
            assertSame(firstNode, onFx(() -> host[0].active().panels().panelNode(first)), "the panel is not recreated");
            assertEquals(40, onFx(firstWidget::getLayoutX), 0.5);
            assertEquals(520, onFx(firstWidget::getWidth), 0.5);
            assertEquals(1, onFx(() -> taskbarIcons(stage[0].getScene().getRoot(), "minimized").size()));

            // Undocking and redocking a restored window still works: the frame never sits in the pane twice.
            fx[0].execute(new WorkspaceCommand.UndockPanel(first, true)).get(5, TimeUnit.SECONDS);
            awaitTrue(firstWidget::isUndocked);
            Thread.sleep(200);
            assertNull(onFx(firstWidget::getParent), "an undocked window leaves the work area");
            fx[0].execute(new WorkspaceCommand.UndockPanel(first, false)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> !firstWidget.isUndocked() && firstWidget.getParent() != null);
            assertEquals(1L, (long) onFx(() -> firstWidget.getParent().getChildrenUnmodifiable().stream()
                    .filter(node -> node == firstWidget).count()));

            // Title-bar drag: Escape aborts without a change, a drop on a rail section docks the instance.
            demo.ui.fx.shell.PerspectiveView view = onFx(() -> host[0].active());
            javafx.geometry.Point2D rail = onFx(() -> {
                javafx.scene.Node section = view.lookup(".tool-rail.left .rail-section");
                var bounds = section.localToScene(section.getBoundsInLocal());
                return new javafx.geometry.Point2D(bounds.getCenterX(), bounds.getCenterY());
            });
            assertEquals(java.util.Optional.of(demo.ui.fx.toolwindow.ToolPlacement.LEFT_TOP),
                    onFx(() -> view.toolLayout().placementAt(rail.getX(), rail.getY())));
            javafx.scene.Node titleBar = onFx(() -> firstWidget.lookup(".panel-header"));
            javafx.geometry.Point2D grip = onFx(() -> {
                var bounds = titleBar.localToScene(titleBar.getBoundsInLocal());
                return new javafx.geometry.Point2D(bounds.getMinX() + 200, bounds.getCenterY());
            });
            onFx(() -> {
                titleBar.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, grip));
                titleBar.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, rail));
                assertTrue(view.lookup(".tool-rail.left .rail-section").getStyleClass().contains("drop-target"),
                        "a valid target is highlighted while dragging");
                stage[0].getScene().getRoot().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
                titleBar.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, rail));
                return null;
            });
            Thread.sleep(300);
            assertTrue(fx[0].active().state().inCenter(first), "an aborted drag changes nothing");
            assertEquals(40, onFx(firstWidget::getLayoutX), 0.5);
            assertFalse(onFx(() -> view.lookup(".tool-rail.left .rail-section").getStyleClass().contains("drop-target")));
            onFx(() -> {
                titleBar.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, grip));
                titleBar.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, rail));
                titleBar.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, rail));
                return null;
            });
            awaitTrue(() -> "LEFT_TOP".equals(fx[0].active().state().placement(first)));
            awaitTrue(() -> firstNode.getScene() != null && view.toolLayout().model().isOpen(first));
            assertTrue(new com.aresstack.aitrader.application.workspace.PanelBounds(40, 30, 520, 320)
                    .near(fx[0].active().state().panel(first).orElseThrow().bounds()), "the floating frame is kept for a later float");
            // The minimized second chart docks into the occupied right-bottom slot without a new instance.
            javafx.scene.Node secondNode = onFx(() -> host[0].active().panels().panelNode(second));
            fx[0].execute(new WorkspaceCommand.MoveTool(second, "RIGHT_BOTTOM", Integer.MAX_VALUE)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> secondNode.getScene() != null && taskbarIcons(stage[0].getScene().getRoot(), "minimized").isEmpty());
            assertTrue(fx[0].active().state().panel(PerspectiveTemplates.NEWS).isPresent()
                    || fx[0].active().state().panelOfKind(com.aresstack.aitrader.application.workspace.PanelKind.NEWS).isPresent(),
                    "the previous slot panel stays");
            // A dragged size reaches the stored arrangement and the next workspace event does not throw it back.
            onFx(() -> {
                view.toolLayout().model().resize(demo.ui.fx.toolwindow.ToolPlacement.Side.RIGHT, 412.0, 0.3);
                return null;
            });
            awaitTrue(() -> fx[0].active().state().tools().width("RIGHT", 0) == 412.0
                    && Double.valueOf(0.3).equals(fx[0].active().state().tools().topShares().get("RIGHT")));
            fx[0].execute(new WorkspaceCommand.ClosePanel(first)).get(5, TimeUnit.SECONDS);
            fx[0].execute(new WorkspaceCommand.ClosePanel(second)).get(5, TimeUnit.SECONDS);
            Thread.sleep(200);
            assertEquals(412.0, onFx(() -> view.toolLayout().model().width(demo.ui.fx.toolwindow.ToolPlacement.Side.RIGHT)));
            assertEquals(0.3, onFx(() -> view.toolLayout().model().topShare(demo.ui.fx.toolwindow.ToolPlacement.Side.RIGHT)));

            // Perspectives: create, rename, switch back; the arrangement is persisted.
            fx[0].execute(new WorkspaceCommand.CreatePerspective("Scalping", "trading")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "Scalping".equals(fx[0].active().state().name()));
            // The built-in templates plus the new one.
            awaitTrue(() -> stage[0].getScene().getRoot().lookupAll(".perspective-tab").size() == PerspectiveTemplates.all().size() + 1);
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

            // Analysis perspective: two chart windows follow the same selection, the second switched to the analysis mode.
            fx[0].execute(new WorkspaceCommand.ActivatePerspective("analysis")).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> "analysis".equals(fx[0].activeId()));
            assertEquals(0, onFx(() -> host[0].active().panels().openPanelCount()),
                    "a template opens no chart without an instrument; the centre stays empty");
            fx[0].execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, index, listing)).get(5, TimeUnit.SECONDS);
            fx[0].execute(new WorkspaceCommand.OpenPanel(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP, null, false)).get(5, TimeUnit.SECONDS);
            fx[0].execute(new WorkspaceCommand.OpenPanel(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP,
                    com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings.defaults().withAnalysis(true), false))
                    .get(5, TimeUnit.SECONDS);
            awaitTrue(() -> host[0].active().panels().openPanelCount() == 2);
            // Lookups are scoped to the active perspective; the other perspectives keep their windows alive but hidden.
            awaitTrue(() -> timeframeSwitches(host[0]).size() == 2
                    && host[0].active().panels().lookupAll(".legend-pill").size() >= 10);
            onFx(() -> {
                // The switch in the first window turns that chart into the multi-timeframe view too, and back.
                var switches = timeframeSwitches(host[0]);
                assertEquals(1, switches.stream().filter(javafx.scene.control.ToggleButton::isSelected).count(), "one window shows the other view");
                switches.stream().filter(s -> !s.isSelected()).findFirst().orElseThrow().fire();
                return null;
            });
            awaitTrue(() -> fx[0].active().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                    .allMatch(panel -> ((com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings) panel.settings()).analysis()));
            awaitTrue(() -> host[0].active().panels().lookupAll(".legend-pill").size() >= 20);
            onFx(() -> {
                var switches = timeframeSwitches(host[0]);
                assertEquals(2, switches.stream().filter(javafx.scene.control.ToggleButton::isSelected).count(), "each view has the switch, one of them is seen");
                switches.getFirst().fire();
                return null;
            });
            awaitTrue(() -> fx[0].active().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                    .filter(panel -> ((com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings) panel.settings()).analysis()).count() == 1);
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
            // Venue comparison: both listings live side by side; a double-click opens a new chart on that venue.
            fx[0].execute(WorkspaceCommand.OpenPanel.of(com.aresstack.aitrader.application.workspace.PanelKind.EXCHANGES))
                    .get(5, TimeUnit.SECONDS);
            awaitTrue(() -> host[0].active().panels().openPanelCount() == 3);
            awaitTrue(() -> {
                TableView<?> venues = (TableView<?>) stage[0].getScene().lookup("#exchange-comparison");
                return venues != null && venues.getItems().size() == 2
                        && venues.getItems().stream().allMatch(row -> ((com.aresstack.aitrader.application.exchanges.VenueOffer) row)
                                .quote().bid().isPresent());
            });
            Thread.sleep(300);
            onFx(() -> {
                Theme.METAL.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-exchanges.png");
                @SuppressWarnings("unchecked")
                TableView<com.aresstack.aitrader.application.exchanges.VenueOffer> venues =
                        (TableView<com.aresstack.aitrader.application.exchanges.VenueOffer>) stage[0].getScene().lookup("#exchange-comparison");
                venues.getItems().stream().filter(row -> row.listing().equals(usListing)).findFirst()
                        .ifPresent(row -> venues.getSelectionModel().select(row));
                venues.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 2,
                        false, false, false, false, true, false, false, true, false, false, null));
                return null;
            });
            awaitTrue(() -> host[0].active().panels().openPanelCount() == 4);
            awaitTrue(() -> fx[0].active().state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.CHART
                    && !panel.linked() && fx[0].active().state().selectionOf(panel.panelId())
                    .map(selection -> usListing.equals(selection.listing())).orElse(false)));
            // Not the last request: the charts that made room for the new one load once more in their new size.
            awaitTrue(() -> everRequested.contains(usListing));
            assertEquals(listing, fx[0].active().state().selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().listing(),
                    "the linked charts keep their venue");

            // Company and analyst panels in their slot follow the focused central window: the new chart.
            fx[0].execute(new WorkspaceCommand.ShowTool("company", true)).get(5, TimeUnit.SECONDS);
            PanelState companyPanel = fx[0].active().state().panelOfKind(PanelKind.COMPANY).orElseThrow();
            assertTrue(companyPanel.followsFocus(), "side windows follow the focus without a choice of their own");
            awaitTrue(() -> fx[0].active().state().selectionOf(companyPanel.panelId())
                    .map(selection -> usListing.equals(selection.listing())).orElse(false));
            assertTrue(onFx(() -> chainOf(stage[0], companyPanel)).startsWith("Verknüpft mit dem aktiven Fenster"), "its chain says so");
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
            // Naming an instrument in a side window unlinks it, and as the one worked in it leads the others.
            PanelState analystsPanel = fx[0].active().state().panelOfKind(PanelKind.ANALYSTS).orElseThrow();
            assertTrue(fx[0].execute(new WorkspaceCommand.AssignInstrument(analystsPanel.panelId(), index, listing, null))
                    .get(5, TimeUnit.SECONDS).ok());
            awaitTrue(() -> chainOf(stage[0], analystsPanel).startsWith("Unverknüpft"));
            assertEquals(listing, fx[0].active().state().selectionOf(analystsPanel.panelId()).orElseThrow().listing());
            assertEquals(listing, fx[0].active().state().selectionOf(companyPanel.panelId()).orElseThrow().listing());
            String venueChart = fx[0].active().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART && !panel.linked())
                    .filter(panel -> fx[0].active().state().selectionOf(panel.panelId()).map(selection -> usListing.equals(selection.listing())).orElse(false))
                    .findFirst().orElseThrow().panelId();
            fx[0].execute(new WorkspaceCommand.FocusPanel(venueChart)).get(5, TimeUnit.SECONDS);
            // Back in the chart, the linked side window shows the chart's instrument again.
            awaitTrue(() -> usListing.equals(fx[0].active().state().selectionOf(companyPanel.panelId()).orElseThrow().listing()));
            assertEquals(listing, fx[0].active().state().selectionOf(analystsPanel.panelId()).orElseThrow().listing());
            onFx(() -> {
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "app-metal-analysts-unlinked.png");
                return null;
            });
            fx[0].execute(new WorkspaceCommand.LinkPanel(analystsPanel.panelId(), WorkspaceState.FOCUS_GROUP)).get(5, TimeUnit.SECONDS);
            awaitTrue(() -> chainOf(stage[0], analystsPanel).startsWith("Verknüpft mit dem aktiven Fenster"));
            assertEquals(usListing, fx[0].active().state().selectionOf(analystsPanel.panelId()).orElseThrow().listing());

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
            // A moved main window is remembered without closing it first.
            onFx(() -> {
                stage[0].setX(210);
                return null;
            });
            awaitTrue(() -> java.util.Optional.of(new demo.ui.fx.window.WindowPlacement(210, 60, 1500, 900, false))
                    .equals(new demo.ui.fx.workspace.JsonWindowPlacementStore(home.resolve("window.json")).load()),
                    () -> Files.readString(home.resolve("window.json")));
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

    /** The star in a row of the search results. */
    private static java.util.Optional<demo.ui.fx.watchlist.StarButton> star(Node root, int rowIndex) {
        return root.lookupAll("#search-results .watchlist-star").stream().map(demo.ui.fx.watchlist.StarButton.class::cast)
                .filter(button -> button.getParent() instanceof TableCell<?, ?> cell && cell.getIndex() == rowIndex)
                .findFirst();
    }

    /** Task bar icons in the given state: "active", "covered" or "minimized". */
    private static java.util.Set<javafx.scene.Node> taskbarIcons(javafx.scene.Node root, String state) {
        javafx.css.PseudoClass pseudo = javafx.css.PseudoClass.getPseudoClass(state);
        return root.lookupAll(".taskbar-window").stream().filter(node -> node.getPseudoClassStates().contains(pseudo))
                .collect(java.util.stream.Collectors.toSet());
    }

    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, javafx.geometry.Point2D scene) {
        return new MouseEvent(type, scene.getX(), scene.getY(), scene.getX(), scene.getY(), MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, true, false, false, null);
    }

    /** Layout bounds of a node in its parent: x, y, width, height. */
    private static double[] bounds(javafx.scene.Node node) {
        var b = node.getBoundsInParent();
        return new double[] {b.getMinX(), b.getMinY(), b.getWidth(), b.getHeight()};
    }

    /** A synthetic event of one button at a scene point, with the buttons that are held at that moment. */
    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, javafx.geometry.Point2D scene, MouseButton button,
                                    boolean primaryDown, boolean secondaryDown) {
        return new MouseEvent(type, scene.getX(), scene.getY(), scene.getX(), scene.getY(), button, 1,
                false, false, false, false, primaryDown, false, secondaryDown, false, false, false, null);
    }

    /** A synthetic mouse event at a scene point; the buttons held are what the drag handlers look at. */
    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, javafx.geometry.Point2D scene, boolean primary, boolean secondary) {
        return new MouseEvent(type, scene.getX(), scene.getY(), scene.getX(), scene.getY(),
                type == MouseEvent.MOUSE_RELEASED ? MouseButton.PRIMARY : primary ? MouseButton.PRIMARY : MouseButton.NONE, 1,
                false, false, false, false, primary, false, secondary, false, false, false, null);
    }

    /** The switches between chart and multi-timeframe view that can be seen, one in every chart window. */
    private static List<javafx.scene.control.ToggleButton> timeframeSwitches(PerspectiveHost host) {
        return host.active().panels().lookupAll("#chart-timeframes").stream().filter(node -> {
            for (javafx.scene.Node at = node; at != null; at = at.getParent()) if (!at.isVisible()) return false;
            return true;
        }).map(node -> (javafx.scene.control.ToggleButton) node).toList();
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        awaitTrue(condition, () -> "");
    }

    /** Wait for the condition; on timeout the detail (evaluated on the FX thread) names the state found. */
    private static void awaitTrue(Callable<Boolean> condition, Callable<String> detail) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(50);
        }
        fail("Condition not met within timeout. " + onFx(detail));
    }

    /** Every task bar icon with its states and the geometry and stacking index of its window. */
    private static String taskbarReport(javafx.scene.Node root, demo.ui.fx.shell.PanelHost panels) {
        StringBuilder report = new StringBuilder("task bar:");
        for (javafx.scene.Node icon : root.lookupAll(".taskbar-window")) {
            String panelId = String.valueOf(icon.getProperties().get("panelId"));
            demo.ui.fx.window.DockWidget widget = panels.widget(panelId);
            report.append("\n  ").append(panelId).append(' ').append(icon.getPseudoClassStates());
            if (widget != null) {
                report.append(String.format(java.util.Locale.ROOT, " at (%.0f, %.0f) %.0fx%.0f z=%d%s", widget.getLayoutX(), widget.getLayoutY(),
                        widget.getWidth(), widget.getHeight(), panels.getChildren().indexOf(widget), widget.isUndocked() ? " undocked" : ""));
            }
        }
        return report.append("\n  area ").append(panels.getWidth()).append('x').append(panels.getHeight()).toString();
    }

    /** What the chain in a window's title says about it. */
    private static String chainOf(Stage stage, PanelState panel) {
        return ((javafx.scene.control.Button) stage.getScene().lookup("#window-link-" + panel.panelId())).getAccessibleHelp();
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            // The whole program gets its other look and is drawn, twice in one go: that takes a busy machine a while.
            return task.get(30, TimeUnit.SECONDS);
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
