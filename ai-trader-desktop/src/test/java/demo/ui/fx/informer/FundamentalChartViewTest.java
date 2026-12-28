package demo.ui.fx.informer;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The figure chart follows the instrument, offers only real series and draws them under the price. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FundamentalChartViewTest {
    private static final String INDEX_ISIN = "DE0008469008";

    @Test void followsTheInstrumentAndDrawsOnlyWhatTheProviderStated(@TempDir Path home) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        FundamentalChartView.resetPreferences();
        ExecutorService worker = Executors.newCachedThreadPool();
        Instrument share = new Instrument("BSP", "Beispiel SE", "ETR", "EUR", InformerFixtures.ISIN, "000001", null, List.of("ETR"), "BSP", "Aktie");
        Instrument index = new Instrument("IDX", "Beispiel-Index", "ETR", "EUR", INDEX_ISIN, "846900", null, List.of("ETR"), "IDX", "Index");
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
        List<LocalDate> asked = new ArrayList<>();
        MarketOverview overview = new MarketOverview(query -> List.of(share),
                instrument -> List.of(new Listing(new ListingId(instrument.id() + "@ETR"), instrument.id(), "ETR", "Xetra", "EUR", null)),
                (listing, request) -> {
                    synchronized (asked) {
                        asked.add(request.startDate());
                    }
                    List<Candle> candles = new ArrayList<>();
                    double price = 80;
                    for (LocalDate day = request.startDate(); !day.isAfter(LocalDate.now()); day = day.plusDays(7)) {
                        price += Math.sin(day.toEpochDay() / 40.0) * 2 + 0.15;
                        BigDecimal close = BigDecimal.valueOf(Math.round(price * 100) / 100.0);
                        candles.add(new Candle(day.atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(), close, close, close, close, 0L));
                    }
                    return new HistoricalDataSnapshot(listing, request.period(), candles, null, null);
                }, null, List::of);
        JsonSecurityInfoStore store = new JsonSecurityInfoStore(home.resolve("informer"));
        store.appendFundamentals(InformerFixtures.fundamentals(Instant.now().minus(Duration.ofHours(2))));
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                if (InformerFixtures.ISIN.equals(isin)) return InformerFixtures.fundamentals(Instant.now());
                return new SecurityFundamentals(isin, "", "", Instant.now(), "Test", "", DataAvailability.UNAVAILABLE, false,
                        CompanyProfile.empty(), List.of(), List.of(), null);
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                return InformerFixtures.analysts(Instant.now());
            }
        };
        SecurityInformation information = new SecurityInformation(port, store, () -> Duration.ofDays(7));
        Watchlists watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        Stage[] stage = new Stage[1];
        try {
            DesktopContext context = onFx(() -> {
                ConnectionController connection = new ConnectionController(broker);
                return new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""), watchlists,
                        new AccountOverviewController(accounts, connection), connection, ListingPreference.first(), worker, null,
                        information, InformerFixtures.derivativeFinder());
            });
            for (Theme theme : Theme.values()) {
                FundamentalChartView view = onFx(() -> {
                    FundamentalChartView created = new FundamentalChartView(context);
                    stage[0] = new Stage();
                    Scene scene = new Scene(created, 760, 520);
                    theme.apply(scene);
                    stage[0].setScene(scene);
                    stage[0].show();
                    created.show(share, null);
                    return created;
                });
                awaitTrue(() -> onFx(view::priceShown));
                onFx(() -> {
                    assertEquals(List.of("Umsatz", "Jahresüberschuss"), view.shownFigures(), "two figures are preset");
                    synchronized (asked) {
                        assertEquals(LocalDate.of(2021, 1, 1), asked.get(asked.size() - 1), "the price starts with the first drawn year");
                    }
                    assertTrue(item(view, "KGV").isSelected() == false && !item(view, "KGV").isDisable(), "two estimate years are a series");
                    assertTrue(item(view, "KBV").isDisable(), "a single year is listed but cannot be chosen");
                    assertTrue(item(view, "Umsatz").isSelected());
                    CheckMenuItem equity = item(view, "Eigenkapitalquote");
                    equity.setSelected(true);
                    equity.fire();
                    return null;
                });
                onFx(() -> {
                    assertEquals(List.of("Umsatz", "Jahresüberschuss", "Eigenkapitalquote"), view.shownFigures());
                    String year = view.readout(2024);
                    assertTrue(year.contains("Geschäftsjahr 2024") && year.contains("Umsatz 34,2 Mrd. EUR")
                            && year.contains("Eigenkapitalquote 60,5523 %"), year);
                    assertEquals("", view.readout(2019), "a year nobody stated has nothing to say");
                    CheckMenuItem valuation = item(view, "KGV");
                    valuation.setSelected(true);
                    valuation.fire();
                    return null;
                });
                onFx(() -> {
                    assertTrue(view.readout(2026).contains("KGV 25,2 (Schätzung des Anbieters)"), view.readout(2026));
                    view.applyCss();
                    view.layout();
                    UiPreview.write(view, "fundamental-chart-" + (theme == Theme.DARK ? "dark" : "metal") + ".png");
                    // An index has no company figures: the window says so and offers nothing to choose.
                    view.show(index, null);
                    return null;
                });
                awaitTrue(() -> onFx(() -> placeholder(view).contains("Keine Jahreskennzahlen")));
                onFx(() -> {
                    assertTrue(view.shownFigures().isEmpty());
                    assertTrue(((MenuButton) view.lookup("#fundamental-chart-figures")).isDisable());
                    // Back on the share the choice is still there.
                    view.show(share, null);
                    assertEquals(List.of("Umsatz", "Jahresüberschuss", "Eigenkapitalquote", "KGV"), view.shownFigures());
                    view.show(null, null);
                    assertEquals("Kein Instrument ausgewählt", placeholder(view));
                    stage[0].close();
                    view.close();
                    FundamentalChartView.resetPreferences();
                    return null;
                });
            }
        } finally {
            FundamentalChartView.resetPreferences();
            worker.shutdownNow();
        }
    }

    private static CheckMenuItem item(FundamentalChartView view, String label) {
        MenuButton button = (MenuButton) view.lookup("#fundamental-chart-figures");
        for (MenuItem group : button.getItems()) {
            for (MenuItem entry : ((Menu) group).getItems()) {
                if (("fundamental-figure-" + label).equals(entry.getId())) return (CheckMenuItem) entry;
            }
        }
        throw new AssertionError("no menu entry for " + label);
    }

    private static String placeholder(FundamentalChartView view) {
        return view.lookup(".placeholder") instanceof Label label ? label.getText() : "";
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("condition not met in time");
            Thread.sleep(50);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
