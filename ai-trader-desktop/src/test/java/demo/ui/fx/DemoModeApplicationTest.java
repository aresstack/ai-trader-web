package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The assembled application in demo mode, exactly as {@code --demo} starts it: no login, no
 * broker, no network. It connects by itself, shows depot, watchlist and a chart, and every kind
 * of window opens on the invented data without an error.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DemoModeApplicationTest {
    @TempDir Path home;

    @Test void theWholeApplicationRunsWithoutLogin() throws Exception {
        Properties before = (Properties) System.getProperties().clone();
        System.setProperty(DemoMode.PROPERTY, "true");
        System.setProperty(DemoMode.TIME_PROPERTY, "2026-03-02T09:30:00Z");
        System.setProperty("aitrader.home", home.toString());
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        List<Throwable> uncaught = new CopyOnWriteArrayList<>();
        AiTraderApplication application = new AiTraderApplication();
        Stage stage = onFx(() -> {
            Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> {
                error.printStackTrace();
                uncaught.add(error);
            });
            Stage created = new Stage();
            application.start(created);
            return created;
        });
        try {
            DesktopContext context = application.context();
            await("the demo connects by itself", () -> onFx(() -> context.connection().state() == ConnectionController.State.CONNECTED));
            assertTrue(onFx(stage::getTitle).contains("Demo-Modus"), "the window says that it shows invented data");
            assertFalse(onFx(() -> stage.getIcons().isEmpty()), "the main window carries the program icon after a real start");
            assertTrue(context.trading().environment().mode() == com.aresstack.aitrader.domain.trading.TradingMode.DEMO);
            await("somebody has the focus", () -> onFx(() -> stage.getScene().getFocusOwner() != null));
            assertFalse(onFx(() -> stage.getScene().getFocusOwner() instanceof javafx.scene.control.TextField),
                    "the program does not start inside its search");

            // Depot, search, listings, history and quotes answer from the demo broker.
            await("the depot loads", () -> onFx(() -> {
                AccountPortfolio portfolio = context.accountOverview().portfolioProperty().get();
                return portfolio != null && !portfolio.positions().isEmpty();
            }));
            List<Instrument> found = context.overview().search("Demo Bank");
            assertEquals(List.of("DEMO-E"), found.stream().map(Instrument::id).toList());
            Listing listing = context.overview().listings(found.getFirst()).getFirst();
            assertTrue(context.overview().marketData(listing).previousClose().isPresent());
            assertFalse(context.news().load().isEmpty());
            assertFalse(context.indices().catalog().isEmpty(), "the market overview starts with the demo indexes");
            assertTrue(context.indices().catalog().indexes().stream().allMatch(index -> index.isin().startsWith("XX")),
                    "no real index next to invented prices");
            assertEquals(DemoMode.WATCHLIST, context.watchlists().all().getFirst().name());
            assertTrue(context.watchlists().all().getFirst().entries().size() >= DemoCompanies.all().size());
            await("the first chart has an instrument", () -> onFx(() ->
                    application.workspaces().active().state().selection(WorkspaceState.DEFAULT_GROUP).isPresent()));
            String isin = onFx(() -> application.workspaces().active().state().selection(WorkspaceState.DEFAULT_GROUP).orElseThrow()
                    .instrument().isin());
            assertTrue(context.securityInfo().refreshFundamentals(isin).available());

            // The ETF screener finds the demo funds through the demo search, and insider reports come from the demo too.
            var etfs = context.research().find(com.aresstack.aitrader.analysis.research.etf.EtfScreener.class).orElseThrow();
            var screening = etfs.run(com.aresstack.aitrader.domain.research.etf.EtfProfile.msciWorld());
            if (etfs.incomplete(screening)) screening = etfs.complete(screening);
            assertTrue(screening.rows().size() >= 3, "demo funds on the world index: " + screening.rows().size());
            assertTrue(screening.rows().stream().allMatch(row -> row.toString().contains("Demo ")), "only invented funds");
            // The screener starts with an invented hit list and can compute the pullback on the demo index itself.
            var screeners = context.research().find(com.aresstack.aitrader.application.research.screener.Screeners.class).orElseThrow();
            assertEquals(3, screeners.latest(com.aresstack.aitrader.adapter.finviz.screener.FinvizScreener.PULLBACK_ID).orElseThrow().rows().size());
            var own = screeners.profile(com.aresstack.aitrader.analysis.research.screener.LocalScreener.DEMO_PULLBACK_ID).orElseThrow();
            var computed = screeners.refresh(own);
            assertTrue(computed.accepted(), computed.message());
            assertTrue(computed.current().orElseThrow().rows().toString().contains("Demo "), computed.current().orElseThrow().rows().toString());
            var world = context.research().find(com.aresstack.aitrader.application.news.CombinedNews.class).orElseThrow();
            assertEquals("Demo-Daten (frei erfunden)", world.labelOf("demo"));
            var insider = context.research().find(com.aresstack.aitrader.application.insider.InsiderTrades.class).orElseThrow();
            assertFalse(insider.load(found.getFirst(), true).ledger().lines().isEmpty(), "invented insider reports");

            // Dates are read without the calendar being open, and a product knows the report of the share behind it.
            var dates = context.research().find(com.aresstack.aitrader.application.events.CalendarReader.class).orElseThrow();
            await("the share behind the demo product is an own value", () -> dates.own().stream()
                    .anyMatch(value -> value.relation() == com.aresstack.aitrader.application.events.OwnValue.Relation.UNDERLYING));
            Instrument product = context.overview().instrument(com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.PRODUCT.instrumentId()).orElseThrow();
            var upcoming = context.research().find(com.aresstack.aitrader.application.events.UpcomingEvents.class).orElseThrow();
            java.time.LocalDate today = java.time.LocalDate.now(DemoMode.clock());
            await("the product is warned of the report", () -> upcoming.between(product, today, today.plusDays(100)).stream()
                    .anyMatch(event -> event.type() == com.aresstack.aitrader.application.events.UpcomingEvent.Type.REPORT));

            // Every kind of window opens on the demo data.
            for (PanelKind kind : PanelKind.values()) {
                application.workspaces().execute(WorkspaceCommand.OpenPanel.of(kind)).get(20, TimeUnit.SECONDS);
                onFx(() -> null);
            }
            Thread.sleep(1500);
            onFx(() -> {
                stage.getScene().getRoot().applyCss();
                stage.getScene().getRoot().layout();
                UiPreview.write(stage.getScene().getRoot(), "demo-mode-application.png");
                return null;
            });
            // A disconnect and a new connect need no login either.
            onFx(() -> { context.connection().disconnect(); return null; });
            await("disconnected", () -> onFx(() -> context.connection().state() == ConnectionController.State.DISCONNECTED));
            onFx(() -> { context.connection().connect(); return null; });
            await("connected again", () -> onFx(() -> context.connection().state() == ConnectionController.State.CONNECTED));
            Thread.sleep(500);
            onFx(() -> null);
        } finally {
            onFx(() -> {
                stage.close();
                application.stop();
                return null;
            });
            demo.ui.fx.research.news.MarketIntel.get().uninstall();
            System.setProperties(before);
            DemoDesk.settle(home);
        }
        assertEquals(List.of(), uncaught.stream().map(Throwable::toString).toList());
        assertTrue(Files.isDirectory(home.resolve("trading")) || Files.exists(home.resolve("perspectives.json")),
                "the demo writes into its own data directory only");
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("not in time: " + what);
            Thread.sleep(50);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(90, TimeUnit.SECONDS);
    }
}
