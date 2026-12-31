package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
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
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Quote table with groups, extra columns and live re-sorting, rendered in both themes. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WatchlistQuoteTableTest {
    @TempDir Path home;

    private final AtomicReference<WatchlistExplorer> explorer = new AtomicReference<>();
    private final Map<String, Consumer<MarketDataSnapshot>> feeds = new ConcurrentHashMap<>();

    private static Listing listing(String id) {
        return new Listing(new ListingId(id + ".ETR"), id, "ETR", "Xetra", "EUR", null);
    }

    private static MarketDataSnapshot quote(Listing listing, String last, String previous, String bid, String ask) {
        Instant now = Instant.now();
        return new MarketDataSnapshot(listing, "realtime",
                Optional.of(new Quote(new BigDecimal(last), new BigDecimal("100"), now)),
                bid == null ? Optional.empty() : Optional.of(new Quote(new BigDecimal(bid), new BigDecimal("1500"), now)),
                ask == null ? Optional.empty() : Optional.of(new Quote(new BigDecimal(ask), new BigDecimal("800"), now)),
                Optional.of(new BigDecimal(previous)), Optional.of(new BigDecimal(previous)),
                Optional.of(new BigDecimal(last).add(BigDecimal.ONE)), Optional.of(new BigDecimal(previous).subtract(BigDecimal.ONE)),
                Optional.of(new BigDecimal("1234567")), now);
    }

    /** The next alarm of a value, as another part of the application would supply it. */
    private static final class Alarms implements SuppliedColumn {
        private final Map<String, String> next = new ConcurrentHashMap<>(Map.of("SAP", "120,00"));
        private volatile Runnable changed = () -> { };

        @Override public QuoteColumn column() { return QuoteColumn.ALERT; }
        @Override public Object value(WatchlistEntry entry) { return next.get(entry.listing().instrumentId()); }
        @Override public void show(javafx.scene.control.IndexedCell<?> cell, WatchlistEntry entry, Object value) {
            cell.setText(value == null ? "" : "bei " + value);
        }
        @Override public Subscription onChange(Runnable listener) {
            changed = listener;
            return () -> changed = () -> { };
        }
    }

    @Test void groupsSortLiveAndRestoreTheLayout() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Alarms alarms = new Alarms();
        Listing sap = listing("SAP"), sie = listing("SIE"), aapl = listing("AAPL"), msft = listing("MSFT"), bas = listing("BAS");
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { return null; }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                feeds.put(value.instrumentId(), onSnapshot);
                return () -> feeds.remove(value.instrumentId());
            }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, marketData, List::of);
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
        ExecutorService worker = Executors.newSingleThreadExecutor();
        Watchlists watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        Watchlist list = watchlists.create("Strategien");
        watchlists.replace(new Watchlist(list.id(), list.name(), List.of(
                new WatchlistEntry("SAP SE", sap, "DAX", "DE0007164600", "716460"),
                new WatchlistEntry("Apple", aapl, "USA", "US0378331005", "865985"),
                new WatchlistEntry("Siemens", sie, "DAX", "DE0007236101", "723610"),
                new WatchlistEntry("Microsoft", msft, "USA", "US5949181045", "870747"),
                new WatchlistEntry("BASF", bas, "", "", ""))));
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        List<WatchlistSettings> reported = new ArrayList<>();
        AtomicReference<ConnectionController> connection = new AtomicReference<>();
        Stage[] stage = new Stage[1];
        WatchlistSettings layout = WatchlistSettings.defaults().withWatchlist(list.id())
                .withColumnVisible(QuoteColumn.BID, true).withColumnVisible(QuoteColumn.ASK, true)
                .withColumnVisible(QuoteColumn.SPREAD, true).withColumnVisible(QuoteColumn.WKN, true)
                .withSort(QuoteColumn.CHANGE_PERCENT.id(), false);
        try {
            onFx(() -> {
                connection.set(new ConnectionController(broker));
                var bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker);
                FxPerspectives fx = new FxPerspectives(perspectives, bus);
                var context = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""),
                        watchlists, new AccountOverviewController(accounts, connection.get()), connection.get(),
                        ListingPreference.first(), worker);
                SuppliedColumn.offer(context.research(), alarms);
                explorer.set(new WatchlistExplorer(context, fx.active(), layout, reported::add));
                stage[0] = new Stage();
                stage[0].setScene(new Scene(new javafx.scene.layout.StackPane(explorer.get().node()), 620, 300));
                Theme.METAL.apply(stage[0].getScene());
                stage[0].show();
                connection.get().connect();
                return null;
            });
            awaitTrue(() -> feeds.size() == 5 && table() != null);
            push(sap, "110", "100", "109.9", "110.1");   // +10 %
            push(sie, "95", "100", "94.9", "95.2");      // -5 %
            push(aapl, "202", "200", "201.9", "202.2");  // +1 %
            push(msft, "330", "300", null, null);        // +10 %, no bid/ask
            push(bas, "40", "40", "39.9", "40.1");
            awaitTrue(() -> names(table()).equals(List.of("DAX (2)", "SAP SE", "Siemens", "USA (2)", "Microsoft", "Apple",
                    "Ohne Gruppe (1)", "BASF")));

            assertTrue(onFx(this::titlesRunOverTheRow), "a narrow first column does not cut the title of a group");

            // A price change re-sorts within the group, keeps the groups in place and the selection.
            onFx(() -> {
                TreeTableView<?> table = table();
                for (int i = 0; i < table.getExpandedItemCount(); i++) {
                    if ("Siemens".equals(name(table.getTreeItem(i)))) table.getSelectionModel().select(i);
                }
                return null;
            });
            push(sie, "130", "100", "129.9", "130.2");   // +30 %
            awaitTrue(() -> names(table()).subList(0, 3).equals(List.of("DAX (2)", "Siemens", "SAP SE")));
            assertEquals("Siemens", onFx(() -> name(table().getSelectionModel().getSelectedItem())));
            Thread.sleep(800);
            onFx(() -> {
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "watchlist-quotes-metal.png");
                Theme.DARK.apply(stage[0].getScene());
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "watchlist-quotes-dark.png");
                return null;
            });

            // Descending by bid: Microsoft has no bid and stays last in its group.
            sortDescending(QuoteColumn.BID);
            awaitTrue(() -> names(table()).subList(3, 6).equals(List.of("USA (2)", "Apple", "Microsoft")));
            sortDescending(QuoteColumn.CHANGE_PERCENT);
            awaitTrue(() -> names(table()).subList(0, 3).equals(List.of("DAX (2)", "Siemens", "SAP SE")));

            // CSV export and print read the table as shown: group, visible columns in order, entries in
            // display order and raw numbers instead of German display text.
            com.aresstack.aitrader.application.export.CsvTable csv = onFx(() -> explorer.get().exportTable(false));
            assertEquals(List.of("Gruppe", "Name"), csv.headers().subList(0, 2));
            assertTrue(csv.headers().containsAll(List.of("Kurs", "Geld", "Brief", "WKN")), csv.headers().toString());
            assertEquals(List.of("Siemens", "SAP SE", "Microsoft", "Apple", "BASF"),
                    csv.rows().stream().map(row -> row.get(1)).toList());
            assertEquals(List.of("DAX", "DAX", "USA", "USA", ""), csv.rows().stream().map(row -> row.get(0)).toList());
            int lastColumn = csv.headers().indexOf("Kurs");
            int bidColumn = csv.headers().indexOf("Geld");
            assertEquals("130", csv.value(0, lastColumn), "raw price, not \"130,00\"");
            assertEquals("723610", csv.value(0, csv.headers().indexOf("WKN")));
            assertNull(csv.value(2, bidColumn), "a missing bid stays empty");
            onFx(() -> {
                TreeTableView<?> table = table();
                table.getSelectionModel().clearSelection();
                for (int i = 0; i < table.getExpandedItemCount(); i++) {
                    if ("Apple".equals(name(table.getTreeItem(i)))) table.getSelectionModel().select(i);
                }
                return null;
            });
            com.aresstack.aitrader.application.export.CsvTable selection = onFx(() -> explorer.get().exportTable(true));
            assertEquals(1, selection.rows().size(), "the selection export holds the marked entries only");
            assertEquals("Apple", selection.rows().get(0).get(1));
            assertTrue(onFx(() -> explorer.get().options().stream().anyMatch(item -> "Als CSV exportieren …".equals(item.getText()))),
                    "the panel's options menu offers the export");

            // A column switched on in the menu is kept; its width is only kept once the user has set it himself.
            onFx(() -> { choose(QuoteColumn.VOLUME); choose(QuoteColumn.ALERT); return null; });
            awaitTrue(() -> !reported.isEmpty() && reported.get(reported.size() - 1).visibleColumns()
                    .containsAll(List.of(QuoteColumn.VOLUME, QuoteColumn.ALERT)));
            assertTrue(reported.get(reported.size() - 1).columns().stream()
                    .allMatch(column -> column.width() == QuoteColumn.parse(column.id()).orElseThrow().defaultWidth()));

            // What another part supplies is shown and follows its changes.
            awaitTrue(() -> texts().contains("bei 120,00"));
            alarms.next.put("AAPL", "210,00");
            alarms.changed.run();
            awaitTrue(() -> texts().containsAll(List.of("bei 120,00", "bei 210,00")));

            // Folding a group is reported as part of this view's layout, also while one of its entries is selected.
            onFx(() -> { table().getRoot().getChildren().get(1).setExpanded(false); return null; });
            awaitTrue(() -> !reported.isEmpty() && reported.get(reported.size() - 1).collapsedGroups().equals(List.of("USA")));
            WatchlistSettings last = reported.get(reported.size() - 1);
            assertEquals(QuoteColumn.CHANGE_PERCENT.id(), last.sortColumn());
            assertTrue(last.visibleColumns().contains(QuoteColumn.SPREAD));

            // A restart restores the layout from the stored settings: same order, folded group.
            onFx(() -> {
                explorer.get().close();
                var bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker);
                var context = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""),
                        watchlists, new AccountOverviewController(accounts, connection.get()), connection.get(),
                        ListingPreference.first(), worker);
                explorer.set(new WatchlistExplorer(context, new FxPerspectives(perspectives, bus).active(), last, reported::add));
                stage[0].getScene().setRoot(new javafx.scene.layout.StackPane(explorer.get().node()));
                return null;
            });
            awaitTrue(() -> table() != null && table().getRoot().getChildren().size() == 3);
            assertFalse(onFx(() -> table().getRoot().getChildren().get(1).isExpanded()), "USA stays folded");
            assertEquals(QuoteColumn.CHANGE_PERCENT, onFx(() -> table().getSortOrder().get(0).getUserData()));
            onFx(() -> { explorer.get().close(); stage[0].close(); connection.get().close(); return null; });
        } finally {
            worker.shutdownNow();
            Platform.exit();
        }
    }

    private void push(Listing listing, String last, String previous, String bid, String ask) throws Exception {
        MarketDataSnapshot snapshot = quote(listing, last, previous, bid, ask);
        awaitTrue(() -> feeds.containsKey(listing.instrumentId()));
        feeds.get(listing.instrumentId()).accept(snapshot);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void sortDescending(QuoteColumn quote) throws Exception {
        onFx(() -> {
            TreeTableView table = table();
            javafx.scene.control.TreeTableColumn column = (javafx.scene.control.TreeTableColumn) table.getColumns().stream()
                    .filter(c -> ((javafx.scene.control.TreeTableColumn) c).getUserData() == quote).findFirst().orElseThrow();
            column.setSortType(javafx.scene.control.TreeTableColumn.SortType.DESCENDING);
            table.getSortOrder().setAll(List.of(column));
            return null;
        });
    }

    private void choose(QuoteColumn quote) {
        table().getColumns().stream().filter(column -> column.getUserData() == quote).findFirst()
                .ifPresent(column -> demo.ui.fx.ui.TableColumns.on(table()).choose(true, column));
    }

    /** The entries on screen. */
    private List<String> texts() throws Exception {
        return onFx(() -> table().lookupAll(".tree-table-cell").stream()
                .map(cell -> ((javafx.scene.control.Labeled) cell).getText()).filter(java.util.Objects::nonNull).toList());
    }

    private TreeTableView<?> table() {
        return (TreeTableView<?>) explorer.get().node().lookup("#watchlist-entries");
    }

    private static List<String> names(TreeTableView<?> table) throws Exception {
        return onFx(() -> {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < table.getExpandedItemCount(); i++) names.add(name(table.getTreeItem(i)));
            return names;
        });
    }

    /** The titles of the groups are drawn in full, while everything else stays within its column. */
    private boolean titlesRunOverTheRow() {
        table().applyCss();
        table().layout();
        int titles = 0;
        for (javafx.scene.Node node : table().lookupAll(".tree-table-cell")) {
            javafx.scene.control.Label title = (javafx.scene.control.Label) node.lookup(".watch-title");
            if (title != null && title.getWidth() < Math.floor(title.prefWidth(-1))) return false;
            if (node.getClip() == null != (title != null)) return false;
            if (title != null) titles++;
        }
        return titles == 3;
    }

    private static String name(TreeItem<?> item) {
        if (item == null) return null;
        return item.getValue() == null ? null : item.getValue().toString();
    }

    /** The window may be building its rows at any moment, so whoever looks at them does so on its thread. */
    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(25);
        }
        assertTrue(onFx(condition), "condition not met in time");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        if (Platform.isFxApplicationThread()) return operation.call();
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        // The first picture of a table takes its time on a machine that runs other tests as well.
        return task.get(60, TimeUnit.SECONDS);
    }
}
