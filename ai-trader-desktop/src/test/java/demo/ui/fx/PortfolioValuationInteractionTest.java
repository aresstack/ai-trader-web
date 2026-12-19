package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.PositionValuation;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.PositionValuationModel;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic non-empty depots only; no account data reaches the test or its output. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PortfolioValuationInteractionTest {
    private static final Instant NOW = Instant.parse("2026-12-18T14:00:00Z");

    @Test void valuesPositionsShowsDataQualityAndSwitchesAccounts() throws Exception {
        Instrument stock = new Instrument("SYN-EUR", "Synthetic Stock AG", "", "", "XS0000000001", "SYN001",
                BigDecimal.ONE, List.of("SYNX"));
        Instrument foreign = new Instrument("SYN-USD", "Synthetic Corp", "", "", "XS0000000002", "SYN002",
                BigDecimal.ONE, List.of("SYNN"));
        AccountId withPositions = new AccountId("SYNTHETIC_A");
        AccountId empty = new AccountId("SYNTHETIC_B");
        AccountDataPort accounts = new AccountDataPort() {
            @Override public List<AccountId> accounts() { return List.of(withPositions, empty); }
            @Override public AccountPortfolio portfolio(AccountId account) {
                if (account.equals(empty)) return new AccountPortfolio(BigDecimal.ZERO, "EUR", List.of());
                return new AccountPortfolio(new BigDecimal("1100"), "EUR", List.of(
                        new AccountPosition("SYN-EUR", new BigDecimal("10"), new BigDecimal("50"), new BigDecimal("600")),
                        new AccountPosition("SYN-USD", new BigDecimal("5"), new BigDecimal("90"), new BigDecimal("500")),
                        new AccountPosition("SYN-UNKNOWN", new BigDecimal("1"), new BigDecimal("1"), null)));
            }
            @Override public List<AccountCash> cash(AccountId account) {
                return List.of(new AccountCash("EUR", new BigDecimal("100")), new AccountCash("USD", new BigDecimal("20")));
            }
        };
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return List.of(); }
            @Override public Optional<Instrument> resolve(String id) {
                return Optional.ofNullable(id.equals("SYN-EUR") ? stock : id.equals("SYN-USD") ? foreign : null);
            }
        };
        MarketDataPort quotes = listing -> new MarketDataSnapshot(listing, "realtime",
                Optional.of(new MarketDataSnapshot.Quote(listing.currency().equals("EUR") ? new BigDecimal("60")
                        : new BigDecimal("110"), BigDecimal.ONE,
                        listing.currency().equals("EUR") ? NOW.minusSeconds(30) : NOW.minusSeconds(7200))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), NOW);
        MarketOverview market = new MarketOverview(search, instrument -> List.of(new Listing(
                new ListingId(instrument.id() + ".X"), instrument.id(), instrument.exchangeIds().get(0),
                "Synthetic Exchange", instrument.id().equals("SYN-EUR") ? "EUR" : "USD", BigDecimal.ONE)),
                null, quotes, List::of);
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
        };
        List<String> charted = new CopyOnWriteArrayList<>();
        ConnectionController[] connection = new ConnectionController[1];
        AccountOverviewController[] overview = new AccountOverviewController[1];
        PositionValuationModel[] model = new PositionValuationModel[1];
        PortfolioView[] view = new PortfolioView[1];
        Stage[] stage = new Stage[1];
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test started the toolkit.
        }
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                overview[0] = new AccountOverviewController(accounts, connection[0]);
                model[0] = new PositionValuationModel(overview[0], market, ListingPreference.first(), Runnable::run,
                        Clock.fixed(NOW, ZoneOffset.UTC));
                PortfolioView.Actions actions = new PortfolioView.Actions(
                        value -> charted.add(value.position().instrumentId()), value -> { }, value -> { },
                        value -> { }, value -> { });
                view[0] = new PortfolioView(overview[0], model[0], actions);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 1300, 500));
                stage[0].show();
                connection[0].connect();
                return null;
            });
            assertTrue(waitFor(() -> model[0].rows().size() == 3
                    && model[0].rows().get(0).lastPrice() != null && model[0].rows().get(1).lastPrice() != null));
            onFx(() -> {
                PositionValuation euro = model[0].rows().get(0);
                assertEquals("Synthetic Stock AG", euro.displayName());
                assertEquals(0, new BigDecimal("100").compareTo(euro.unrealisedProfit()));
                assertEquals("+20,00 %", PortfolioView.percent(euro.unrealisedProfitPercent()));
                PositionValuation dollar = model[0].rows().get(1);
                assertEquals("USD", dollar.priceCurrency());
                assertEquals(0, new BigDecimal("50").compareTo(dollar.unrealisedProfit()));
                assertEquals(PositionValuation.PriceStatus.STALE, dollar.priceStatus());
                assertEquals("SYN-UNKNOWN", model[0].rows().get(2).displayName());
                assertNull(model[0].rows().get(2).marketValue());
                String profit = ((Label) view[0].lookup("#portfolio-profit")).getText();
                assertTrue(profit.contains("unvollständig"), profit);
                String quality = ((Label) view[0].lookup("#portfolio-quality")).getText();
                assertTrue(quality.contains("1 ohne Kurs") && quality.contains("1 mit veraltetem Kurs"), quality);
                String cash = ((Label) view[0].lookup("#portfolio-cash")).getText();
                assertTrue(cash.contains("100,00 EUR") && cash.contains("20,00 USD"), cash);
                assertTrue(((Label) view[0].lookup("#portfolio-net-value")).getText().contains("1.100,00 EUR"));
                TableView<?> table = (TableView<?>) view[0].lookup("#portfolio-positions");
                table.layout();
                TableRow<?> first = (TableRow<?>) table.lookupAll(".table-row-cell").stream()
                        .filter(node -> ((TableRow<?>) node).getIndex() == 0).findFirst().orElseThrow();
                ContextMenu menu = first.getContextMenu();
                @SuppressWarnings("unchecked")
                TableView<PositionValuation> typed = (TableView<PositionValuation>) table;
                typed.getSortOrder().add(typed.getColumns().get(0));
                typed.getColumns().get(0).setSortType(javafx.scene.control.TableColumn.SortType.DESCENDING);
                typed.sort();
                assertEquals("SYN-UNKNOWN", typed.getItems().get(0).displayName());
                assertEquals("Synthetic Stock AG", model[0].rows().get(0).displayName());
                typed.getSortOrder().clear();
                menu.getItems().get(0).fire();
                return null;
            });
            assertEquals(List.of("SYN-EUR"), charted);
            onFx(() -> {
                overview[0].select(empty);
                return null;
            });
            assertTrue(waitFor(() -> overview[0].portfolioProperty().get() != null
                    && overview[0].portfolioProperty().get().positions().isEmpty() && model[0].rows().isEmpty()));
            onFx(() -> {
                assertEquals("", ((Label) view[0].lookup("#portfolio-profit")).getText());
                assertTrue(((Label) view[0].lookup("#portfolio-net-value")).getText().contains("0,00 EUR"));
                view[0].close();
                model[0].close();
                overview[0].close();
                stage[0].close();
                connection[0].close();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private static boolean waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (onFx(condition::getAsBoolean)) return true;
            Thread.sleep(20);
        }
        return false;
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<T>(operation);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
