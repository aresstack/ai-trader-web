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
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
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

/**
 * The screener list in the running interface, with a synthetic broker and synthetic tables:
 * invented symbols, companies, ISINs and figures.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ScreenerViewTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2031-03-10T21:30:00Z"), ZoneOffset.UTC);
    private static final String HEADER = "No.\tTicker\tMarket Cap\tDividend\tROE\tDebt/Eq\tOper M\tEarnings\tPrice\tChange\tVolume";
    private static final String FOUR = "#1 / 4 Total\n" + HEADER + "\n"
            + "1\tAAAT\t38.25B\t4.51%\t21.69%\t1.25\t44.48%\tMar 12/b\t107.46\t-2.14%\t3,104,220\n"
            + "2\tBBBT\t19.17B\t4.39%\t22.16%\t1.27\t4.38%\tFeb 20/a\t91.88\t-4.21%\t5,220,100\n"
            + "3\tXYZ\t46.29B\t2.85%\t3.10%\t1.43\t16.55%\tSep 08/b\t32.62\t-2.10%\t9,871,002\n"
            + "4\tDDDT\t14.70B\t2.66%\t24.91%\t4.21\t30.74%\t-\t105.07\t-6.50%\t4,410,950\n";
    private static final String WITHOUT_FIRST = "#1 / 2 Total\n" + HEADER + "\n"
            + "1\tBBBT\t19.17B\t4.39%\t22.16%\t1.27\t4.38%\tFeb 20/a\t91.88\t-4.21%\t5,220,100\n"
            + "2\tDDDT\t14.70B\t2.66%\t24.91%\t4.21\t30.74%\t-\t105.07\t-6.50%\t4,410,950\n";

    private static final List<Instrument> BROKER = List.of(
            stock("i-aaat", "Alphatest Corp", "US0000000A11", "AAAT"), stock("i-bbbt", "Betatest Inc", "US0000000B22", "BBBT"),
            stock("i-xyz1", "Xylo Zinc Inc", "US0000000X11", "XYZ"), stock("i-xyz2", "XY Zeta plc", "GB0000000X22", "XYZ"),
            stock("i-dddt", "Deltatest Co", "US0000000D44", "DDDT"));

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    private static Instrument stock(String id, String name, String isin, String symbol) {
        return new Instrument(id, name, "NYSE", "USD", isin, "", BigDecimal.ONE, List.of("NYS"), symbol, "Aktie");
    }

    private static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + "@NYS"), instrument.id(), "NYS", "NYSE", "USD", BigDecimal.ONE);
    }

    @Test void hitsEarningsSelectionWatchlistAndFailedRuns(@TempDir Path home) throws Exception {
        List<URI> finvizRequests = new CopyOnWriteArrayList<>();
        CountDownLatch slowExport = new CountDownLatch(1);
        FinvizAccess[] access = {FinvizAccess.none()};
        FinvizScreener finviz = new FinvizScreener(() -> access[0], address -> {
            finvizRequests.add(address);
            slowExport.await(60, TimeUnit.SECONDS);
            return new FinvizHttp.Response(200, "\"No.\",\"Ticker\",\"Earnings Date\"\n1,\"AAAT\",\"3/12/2031 8:30:00 AM\"\n");
        }, CLOCK);
        Screeners screeners = new Screeners(finviz, new JsonScreenerStore(home.resolve("screener")), CLOCK);
        // The broker knows the report day of one security, without the market phase.
        EarningsCalendarPort brokerEarnings = new EarningsCalendarPort() {
            @Override public String sourceName() { return "comdirect"; }
            @Override public Optional<EarningsDate> earnings(String isin) {
                return isin.equals("US0000000A11") ? Optional.of(EarningsDate.of(LocalDate.of(2031, 3, 12), EarningsDate.Phase.UNKNOWN)) : Optional.empty();
            }
        };
        ScreenerDesk desk = new ScreenerDesk(screeners, null, brokerEarnings, CLOCK);

        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) {
                String wanted = query.toUpperCase(Locale.ROOT);
                return BROKER.stream().filter(instrument -> instrument.symbol().equals(wanted)).toList();
            }
            @Override public Optional<Instrument> resolve(String instrumentId) {
                return BROKER.stream().filter(instrument -> instrument.id().equals(instrumentId)).findFirst();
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
        MarketOverview overview = new MarketOverview(search, instrument -> List.of(listing(instrument)), null, marketData, List::of);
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
        Watchlist marked = watchlists.create("Vorgemerkt");
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        Stage[] stage = new Stage[1];
        ScreenerView[] view = new ScreenerView[1];
        FxPerspectives[] fx = new FxPerspectives[1];
        try {
            onFx(() -> {
                ConnectionController connection = new ConnectionController(broker);
                var bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker);
                fx[0] = new FxPerspectives(perspectives, bus);
                var context = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""), watchlists,
                        new AccountOverviewController(accounts, connection), connection, ListingPreference.first(), worker);
                view[0] = new ScreenerView(context, fx[0].active(), desk);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 1000, 420));
                Theme.DARK.apply(stage[0].getScene());
                stage[0].show();
                connection.connect();
                return null;
            });

            // S6-01: the preset profile shows exactly five filters, the view and the order.
            String filters = onFx(() -> profiles().getTooltip().getText());
            assertTrue(filters.startsWith("Filter (5, gelten gemeinsam): S&P 500 · Kurs über SMA 200 · RSI (14) unter 40 · Tagesverlust über 2 %"), filters);
            assertTrue(filters.contains("Ansicht: Financial") && filters.contains("Sortierung: Earnings Date absteigend"), filters);
            assertTrue(onFx(() -> ((Button) stageRoot().lookup("#screener-refresh")).getTooltip().getText()).contains("die kopierte Ergebnistabelle hier einfügen"));

            // S6-03: four rows without RSI or SMA columns, in source order.
            onFx(() -> { view[0].importText(FOUR, false); return null; });
            awaitTrue(() -> onFx(() -> table().getItems().size() == 4));
            assertEquals(List.of("AAAT", "BBBT", "XYZ", "DDDT"), symbols());
            awaitTrue(() -> onFx(() -> label("#screener-status").getText().contains("manuell eingefügt")));
            String status = onFx(() -> label("#screener-status").getText());
            assertTrue(status.startsWith("4 Treffer · übernommen "), status);

            // Hits are assigned to broker instruments; the ambiguous symbol stays open (S6-08).
            awaitTrue(() -> onFx(() -> hit("DDDT").link().isPresent() && hit("AAAT").link().isPresent()));
            awaitTrue(() -> onFx(() -> hit("XYZ").name().contains("mehrdeutig")));
            assertTrue(onFx(() -> hit("XYZ").link().isEmpty()));
            assertEquals(2, onFx(() -> hit("XYZ").candidates().size()));
            assertEquals("i-aaat", onFx(() -> hit("AAAT").link().orElseThrow().instrumentId()));

            // S6-04: the broker's date stays, the screener adds the market phase, both sources show.
            awaitTrue(() -> onFx(() -> "comdirect".equals(hit("AAAT").earnings().dateSource())));
            assertEquals("12.03.31 · vor US-Handelsbeginn · in 2 Tagen · comdirect, Phase: Finviz", earningsText("AAAT"));
            // S6-05: past, unclear year, empty.
            assertEquals("20.02.31 · nach US-Handelsschluss · vergangen · Finviz", earningsText("BBBT"));
            assertFalse(onFx(() -> hit("BBBT").earnings().nextReport()));
            assertEquals("Sep 08/b (Jahr unklar)", earningsText("XYZ"));
            assertEquals("–", earningsText("DDDT"));
            awaitTrue(() -> onFx(() -> quoteText("AAAT").startsWith("106,90 USD")));
            snapshot(stage[0], Theme.DARK, "screener-hits-dark.png");

            // S6-06: Enter or a double click on a hit sets the instrument the linked chart and news windows follow.
            onFx(() -> {
                table().getSelectionModel().select(hit("AAAT"));
                table().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                return null;
            });
            awaitTrue(() -> onFx(() -> fx[0].active().selection(WorkspaceState.DEFAULT_GROUP)
                    .map(selection -> selection.instrument().id().equals("i-aaat")).orElse(false)));
            onFx(() -> { view[0].addToWatchlist(marked.id()); return null; });
            awaitTrue(() -> watchlists.find(marked.id()).orElseThrow().entries().size() == 1);
            assertEquals("US0000000A11", watchlists.find(marked.id()).orElseThrow().entries().get(0).isin());

            // A manual assignment decides the ambiguous symbol and is remembered.
            onFx(() -> { view[0].assign(hit("XYZ"), BROKER.get(2)); return null; });
            assertEquals("i-xyz1", onFx(() -> hit("XYZ").link().orElseThrow().instrumentId()));

            // S6-07: announced hits with an empty table are an error; the valid list stays.
            onFx(() -> { view[0].importText("#1 / 4 Total\n" + HEADER + "\n", false); return null; });
            awaitTrue(() -> onFx(() -> label("#screener-warning").isVisible()));
            assertTrue(onFx(() -> label("#screener-warning").getText()).contains("Lesefehler"));
            assertEquals(4, onFx(() -> table().getItems().size()));

            // The next run no longer lists the marked hit: the watchlist keeps it (S6-06).
            onFx(() -> { view[0].importText(WITHOUT_FIRST, false); return null; });
            awaitTrue(() -> onFx(() -> table().getItems().size() == 2));
            assertFalse(onFx(() -> label("#screener-warning").isVisible()));
            assertEquals(1, watchlists.find(marked.id()).orElseThrow().entries().size());

            // Confirmed zero hits empty the list.
            onFx(() -> { view[0].importText("", true); return null; });
            awaitTrue(() -> onFx(() -> table().getItems().isEmpty()));
            assertEquals(1, watchlists.find(marked.id()).orElseThrow().entries().size());

            // S6-02: a second profile with RSI below 30; both come back independently.
            onFx(() -> { view[0].importText(FOUR, false); return null; });
            awaitTrue(() -> onFx(() -> table().getItems().size() == 4));
            awaitTrue(() -> onFx(() -> hit("XYZ").link().isPresent()));
            snapshot(stage[0], Theme.METAL, "screener-hits-metal.png");
            onFx(() -> {
                view[0].saveProfile(true, "S&P 500 · RSI unter 30", "idx_sp500 ta_sma200_pa ta_rsi_os30 ta_change_d2 sh_avgvol_o2000");
                return null;
            });
            assertEquals(2, onFx(() -> profiles().getItems().size()));
            assertTrue(onFx(() -> profiles().getTooltip().getText()).contains("RSI (14) unter 30"));
            assertTrue(onFx(() -> table().getItems().isEmpty()), "the new profile has no run yet");
            ScreenerProfile second = onFx(() -> profiles().getValue());
            ScreenerProfile first = screeners.profile(FinvizScreener.PULLBACK_ID).orElseThrow();
            onFx(() -> { profiles().setValue(first); return null; });
            assertEquals(4, onFx(() -> table().getItems().size()));
            assertTrue(onFx(() -> profiles().getTooltip().getText()).contains("RSI (14) unter 40"));

            // S6-09: a direct run of the first profile ends after the user switched to the second.
            access[0] = new FinvizAccess("", "synthetic-token");
            onFx(() -> { view[0].refresh(); return null; });
            awaitTrue(() -> finvizRequests.size() == 1);
            onFx(() -> { profiles().setValue(second); return null; });
            slowExport.countDown();
            awaitTrue(() -> screeners.latest(first.id()).orElseThrow().rows().size() == 1);
            Thread.sleep(200);
            assertTrue(onFx(() -> table().getItems().isEmpty()), "the late result does not replace the selected profile's list");
            onFx(() -> { profiles().setValue(first); return null; });
            assertEquals(List.of("AAAT"), symbols());
            // S6-10: the whole session made one request, to the screener export.
            assertEquals(1, finvizRequests.size());
            assertEquals("/export.ashx", finvizRequests.get(0).getPath());

            // Further columns of the run only on request.
            assertFalse(columnTitles().contains("Earnings Date"));
            assertEquals(List.of("#", "Ticker", "Unternehmen", "Earnings", "Kurs (comdirect)", "Branche", "Abstand zur Branche"), columnTitles());
        } finally {
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            worker.shutdownNow();
        }

        // Profiles, runs and assignments survive a restart.
        Screeners restarted = new Screeners(finviz, new JsonScreenerStore(home.resolve("screener")), CLOCK);
        assertEquals(2, restarted.profiles().size());
        assertEquals(1, restarted.latest(FinvizScreener.PULLBACK_ID).orElseThrow().rows().size());
        assertEquals("XYZ", restarted.symbolOf("i-xyz1", "").orElseThrow());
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

    private ScreenerView.Hit hit(String symbol) {
        return table().getItems().stream().filter(hit -> hit.row().symbol().equals(symbol)).findFirst().orElseThrow();
    }

    private List<String> symbols() throws Exception {
        return onFx(() -> table().getItems().stream().map(hit -> hit.row().symbol()).toList());
    }

    private List<String> columnTitles() throws Exception {
        return onFx(() -> table().getColumns().stream().map(TableColumn::getText).toList());
    }

    private String earningsText(String symbol) throws Exception {
        return onFx(() -> com.aresstack.aitrader.application.research.screener.EarningsMerge.describe(hit(symbol).earnings(), LocalDate.of(2031, 3, 10)));
    }

    @SuppressWarnings("unchecked")
    private String quoteText(String symbol) {
        TableColumn<ScreenerView.Hit, String> column = (TableColumn<ScreenerView.Hit, String>) table().getColumns().get(4);
        return column.getCellData(hit(symbol));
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
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) return;
            Thread.sleep(25);
        }
        assertTrue(condition.call(), "condition not met in time");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
