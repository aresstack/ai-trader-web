package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.adapter.finviz.screener.FinvizScreener;
import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.research.screener.EarningsCalendarPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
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
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;
import com.aresstack.aitrader.analysis.research.screener.LocalScreener;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;

import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.util.ArrayList;

/**
 * The screener the application computes itself, in the running interface: an invented index,
 * invented companies and invented daily bars behind a synthetic broker.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LocalScreenerViewTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2031-03-10T21:30:00Z"), ZoneOffset.UTC);
    private static final LocalDate LAST = LocalDate.of(2031, 3, 10);

    /** name, ISIN, days of falling prices before the last day, change of the last day, daily volume */
    private record Company(String name, String isin, int falling, double lastChange, long volume) { }

    private static final List<Company> INDEX = List.of(
            new Company("Alphatest Corp", "US0000000A11", 9, -3.0, 3_000_000), new Company("Betatest Inc", "US0000000B22", 9, -5.5, 4_000_000),
            new Company("Gammatest Ltd", "US0000000C33", 0, 0.8, 3_000_000), new Company("Deltatest Co", "US0000000D44", 9, -3.0, 500_000),
            new Company("Epsilontest SA", "US0000000E55", 9, -1.2, 3_000_000), new Company("Zetatest AG", "US0000000F66", 1, -2.5, 3_000_000));

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    private static Instrument stock(Company company) {
        return new Instrument("i-" + company.isin(), company.name(), "NYSE", "USD", company.isin(), "", BigDecimal.ONE, List.of("TGT", "NYSE"), "", "Aktie");
    }

    private static List<Candle> candles(Company company, LocalDate from) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = LAST; days.size() < 280; day = day.minusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.add(0, day);
        }
        List<Candle> candles = new ArrayList<>();
        double close = 100;
        for (int i = 0; i < days.size(); i++) {
            double before = close;
            if (i == days.size() - 1) close = before * (1 + company.lastChange() / 100);
            else if (i >= days.size() - 1 - company.falling()) close = before * 0.99;
            else if (i > 0) close = before * (i % 3 == 0 ? 0.995 : 1.006);
            if (days.get(i).isBefore(from)) continue;
            BigDecimal price = BigDecimal.valueOf(close).setScale(4, RoundingMode.HALF_UP);
            candles.add(new Candle(days.get(i).atStartOfDay(java.time.ZoneId.of("Europe/Berlin")).toInstant(),
                    BigDecimal.valueOf(before).setScale(4, RoundingMode.HALF_UP), price.max(BigDecimal.valueOf(before)), price.min(BigDecimal.valueOf(before)),
                    price, BigDecimal.valueOf(company.volume())));
        }
        return candles;
    }

    @Test void theOwnProfileComputesItsHitsFromBrokerBars(@TempDir Path home) throws Exception {
        List<Instrument> instruments = INDEX.stream().map(LocalScreenerViewTest::stock).toList();
        List<String> historyRequests = new CopyOnWriteArrayList<>();
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) {
                return instruments.stream().filter(instrument -> instrument.isin().equalsIgnoreCase(query)).toList();
            }
            @Override public Optional<Instrument> resolve(String instrumentId) {
                return instruments.stream().filter(instrument -> instrument.id().equals(instrumentId)).findFirst();
            }
        };
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) {
                return new MarketDataSnapshot(value, "delayed", Optional.of(new MarketDataSnapshot.Quote(new BigDecimal("106.90"), null,
                        Instant.parse("2031-03-10T21:00:00Z"))), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.empty(), Instant.parse("2031-03-10T21:00:01Z"));
            }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                return () -> { };
            }
        };
        // Every share is listed at a German venue first and in New York second; the bars are New York's.
        MarketOverview overview = new MarketOverview(search, instrument -> List.of(
                new Listing(new ListingId(instrument.id() + "@TGT"), instrument.id(), "TGT", "Tradegate", "EUR", BigDecimal.ONE),
                new Listing(new ListingId(instrument.id() + "@NYSE"), instrument.id(), "NYSE", "NYSE", "USD", BigDecimal.ONE)),
                (listing, request) -> {
                    historyRequests.add(listing.id().value() + " ab " + request.startDate());
                    Company company = INDEX.stream().filter(candidate -> listing.instrumentId().equals("i-" + candidate.isin())).findFirst().orElseThrow();
                    return new com.aresstack.aitrader.domain.HistoricalDataSnapshot(listing, request.period(),
                            listing.exchangeId().equals("NYSE") ? candles(company, request.startDate()) : List.of(), null, null);
                }, marketData, List::of);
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

        IndexUniverses universes = new IndexUniverses(
                () -> new IndexCatalog(CLOCK.instant(), "Test", "", List.of(new MarketIndex("XX0000000001", "S&P 500 INDEX,RTH", "", null, null, null, List.of()))),
                isin -> Optional.of(new IndexComposition(isin, "S&P 500 INDEX,RTH", CLOCK.instant(), IndexComposition.Status.COMPLETE, INDEX.size(),
                        INDEX.stream().map(company -> new IndexMember(company.isin(), company.name(), null, null, "")).toList(), "Test", null)));
        FinvizScreener finviz = new FinvizScreener(FinvizAccess::none);
        Stage[] stage = new Stage[1];
        ScreenerView[] view = new ScreenerView[1];
        FxPerspectives[] fx = new FxPerspectives[1];
        ScreenerDesk[] desk = new ScreenerDesk[1];
        JsonDailyHistoryStore store = new JsonDailyHistoryStore(home.resolve("history"));
        try {
            onFx(() -> {
                ConnectionController connection = new ConnectionController(broker);
                var bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker);
                fx[0] = new FxPerspectives(perspectives, bus);
                var context = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""), watchlists,
                        new AccountOverviewController(accounts, connection), connection, ListingPreference.first(), worker);
                CachedDailyHistory history = new CachedDailyHistory(new BrokerDailySource(context), store, connected::get, CLOCK);
                LocalScreener local = new LocalScreener(universes, history, connected::get);
                desk[0] = new ScreenerDesk(new Screeners(List.of(finviz, local), new JsonScreenerStore(home.resolve("screener")), CLOCK), null,
                        EarningsCalendarPort.none("comdirect"), CLOCK);
                desk[0].computing(worker);
                view[0] = new ScreenerView(context, fx[0].active(), desk[0]);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 1100, 420));
                Theme.DARK.apply(stage[0].getScene());
                stage[0].show();
                connection.connect();
                return null;
            });

            // Both profiles are offered; the Finviz one still opens at Finviz.
            assertEquals(List.of("S&P 500 · Rücksetzer", "S&P 500 · Rücksetzer (eigene Berechnung)"),
                    onFx(() -> profiles().getItems().stream().map(ScreenerProfile::name).toList()));
            assertTrue(onFx(() -> stageRoot().lookup("#screener-open").isVisible()));

            // The own profile: the same five filters, no page at a provider, no manual step.
            onFx(() -> { profiles().setValue(profiles().getItems().get(1)); return null; });
            String filters = onFx(() -> label("#screener-filters").getText());
            assertTrue(filters.startsWith("Filter (5, gelten gemeinsam): S&P 500 · Kurs über SMA 200 · RSI (14) unter 40 · Tagesverlust über 2 % · "
                    + "Durchschnittliches Tagesvolumen über 2 Mio. Aktien (3 Monate)"), filters);
            assertTrue(filters.contains("Sortierung: Tagesveränderung aufsteigend"), filters);
            assertTrue(onFx(() -> label("#screener-mode").getText()).startsWith("Eigene Berechnung: Indexmitglieder aus der Marktübersicht"));
            assertFalse(onFx(() -> stageRoot().lookup("#screener-open").isVisible()));

            // "Aktualisieren" computes: two of the six members are pullbacks in an uptrend.
            onFx(() -> { view[0].refresh(); return null; });
            awaitTrue(() -> onFx(() -> table().getItems().size() == 2));
            assertEquals(List.of("US0000000B22", "US0000000A11"), onFx(() -> table().getItems().stream().map(hit -> hit.row().symbol()).toList()));
            String status = onFx(() -> label("#screener-status").getText());
            assertTrue(status.startsWith("2 Treffer · übernommen "), status);
            assertTrue(status.contains("selbst berechnet · Datenstand Tagesschluss 10.03.2031 (US-Börsen)"), status);
            List<String> titles = onFx(() -> table().getColumns().stream().map(TableColumn::getText).toList());
            assertTrue(titles.containsAll(LocalScreener.SHOWN), titles.toString());

            // The bars were read at the New York listing, one complete read per member.
            assertEquals(6, historyRequests.size(), historyRequests.toString());
            assertTrue(historyRequests.stream().allMatch(request -> request.contains("@NYSE ab ")), historyRequests.toString());
            DailySeries stored = store.load("us", "US0000000A11").orElseThrow();
            assertTrue(stored.homeListing());
            assertEquals(LAST, stored.last().orElseThrow().session());
            assertEquals(275, stored.bars().size(), "the weekdays of the requested period");

            // The hits are assigned to the broker instruments by their ISIN, so chart and news open the same security.
            awaitTrue(() -> onFx(() -> table().getItems().stream().allMatch(hit -> hit.link().isPresent())));
            assertEquals("i-US0000000B22", onFx(() -> table().getItems().get(0).link().orElseThrow().instrumentId()));
            snapshot(stage[0], Theme.DARK, "screener-local-dark");
            snapshot(stage[0], Theme.METAL, "screener-local-metal");

            // A second run within the reuse time asks the broker for nothing.
            onFx(() -> { view[0].refresh(); return null; });
            awaitTrue(() -> onFx(() -> !stageRoot().lookup("#screener-refresh").isDisabled()));
            assertEquals(6, historyRequests.size());

            // The Finviz profile can be copied into a computed one; its filters stay the same.
            onFx(() -> { profiles().setValue(profiles().getItems().get(0)); view[0].copyAsComputed(); return null; });
            ScreenerProfile copy = onFx(() -> profiles().getValue());
            assertEquals("S&P 500 · Rücksetzer (eigene Berechnung)", copy.name());
            assertEquals(LocalScreener.PROVIDER, copy.provider());
            assertEquals(3, onFx(() -> profiles().getItems().size()));
        } finally {
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            worker.shutdownNow();
        }

        // The computed run survives a restart like any other run.
        ScreenerRun run = new JsonScreenerStore(home.resolve("screener")).latestRun(LocalScreener.PULLBACK_ID).orElseThrow();
        assertEquals(ScreenerTable.Access.COMPUTED, run.mode());
        assertEquals(2, run.rows().size());
    }

    @Test void storedSeriesSurviveARestartUnchanged(@TempDir Path home) {
        JsonDailyHistoryStore store = new JsonDailyHistoryStore(home);
        Listing listing = new Listing(new ListingId("i-a@NYSE"), "i-a", "NYSE", "New York", "USD", new BigDecimal("1"));
        List<DailyBar> bars = List.of(
                new DailyBar(LocalDate.of(2031, 3, 7), new BigDecimal("10.1"), new BigDecimal("10.9"), new BigDecimal("9.95"), new BigDecimal("10.5"), new BigDecimal("1234567")),
                new DailyBar(LocalDate.of(2031, 3, 10), new BigDecimal("10.5"), new BigDecimal("10.6"), new BigDecimal("10.0"), new BigDecimal("10.2"), null));
        DailySeries series = new DailySeries("US0000000A11", "i-a", "AAAT", "Alphatest Corp", "A0TEST", listing, true, LocalDate.of(2030, 1, 2), bars,
                Instant.parse("2031-03-10T21:30:00Z"));
        store.save(HomeMarket.US.id(), series);
        assertEquals(series, store.load("us", "us0000000a11").orElseThrow());
        assertTrue(store.load("de", "US0000000A11").isEmpty(), "each market keeps its own series");
        assertTrue(store.load("us", "../../etc/passwd").isEmpty());
    }

    private TableView<ScreenerView.Hit> table() {
        return table(stageRoot());
    }

    private static javafx.scene.Parent stageRoot() {
        return javafx.stage.Window.getWindows().stream().filter(javafx.stage.Window::isShowing).findFirst().orElseThrow().getScene().getRoot();
    }

    @SuppressWarnings("unchecked")
    private static TableView<ScreenerView.Hit> table(javafx.scene.Parent parent) {
        return (TableView<ScreenerView.Hit>) parent.lookup("#screener-hits");
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<ScreenerProfile> profiles() {
        return (ComboBox<ScreenerProfile>) stageRoot().lookup("#screener-profile");
    }

    private static Label label(String id) {
        return (Label) stageRoot().lookup(id);
    }

    private static void snapshot(Stage stage, Theme theme, String name) throws Exception {
        onFx(() -> {
            theme.apply(stage.getScene());
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            return null;
        });
        Thread.sleep(150);
        onFx(() -> {
            UiPreview.write(stage.getScene().getRoot(), name);
            return null;
        });
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) return;
            Thread.sleep(25);
        }
        assertTrue(condition.call(), "condition not met in time");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(8, TimeUnit.SECONDS);
    }
}
