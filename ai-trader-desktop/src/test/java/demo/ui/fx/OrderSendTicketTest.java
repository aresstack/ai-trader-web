package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoAccount;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoOrderBroker;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoOrderCosts;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** The ticket's costs and send button on the demo's simulated order book, and greyed out on a locked desk. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OrderSendTicketTest {
    @Test void demoDeskShowsCostsAndSendsAfterAYesALockedDeskCannotSend() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Listing listing = new Listing(new ListingId("SYN.TST"), "SYN", "TST", "Testbörse", "EUR", BigDecimal.ONE);
        MarketDataSnapshot snapshot = new MarketDataSnapshot(listing, "realtime", quote("10.1"), quote("10"),
                quote("10.2"), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Instant.EPOCH);
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { return snapshot; }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                onSnapshot.accept(snapshot);
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, marketData, List::of);
        BrokerSessionPort session = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        Clock clock = Clock.systemUTC();
        DemoAccount account = new DemoAccount(clock);
        java.util.function.Function<Listing, BigDecimal[]> bidAsk = value -> new BigDecimal[] {new BigDecimal("10"), new BigDecimal("10.2")};
        DemoOrderCosts costs = new DemoOrderCosts(clock, bidAsk);
        DemoOrderBroker broker = new DemoOrderBroker(account, clock, bidAsk);
        OrderDesk open = OrderDesk.simulated(costs, broker, () -> TradingFixtures.ACCOUNT, clock);
        OrderDesk locked = OrderDesk.locked(costs, broker, () -> TradingFixtures.ACCOUNT, clock, "Orderaufgabe gesperrt");
        var cash = FXCollections.observableArrayList(new AccountCash("EUR", new BigDecimal("100000")));
        OrderPreparationView[] view = new OrderPreparationView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        int before = account.orders(TradingFixtures.ACCOUNT).size();
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(session);
                view[0] = new OrderPreparationView(overview, connection[0], cash, costs, null);
                view[0].attachOrderDesk(locked);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 650));
                stage[0].show();
                view[0].openEntry(new WatchlistEntry("Synthetic AG", listing));
                return null;
            });
            awaitTrue(() -> !((Button) view[0].lookup("#order-ask")).isDisable());
            onFx(() -> {
                Button send = (Button) view[0].lookup("#order-send");
                assertTrue(send.isDisable(), "a locked desk leaves the button greyed out");
                assertEquals("Orderaufgabe gesperrt", send.getTooltip().getText());
                view[0].attachOrderDesk(open);
                assertFalse(send.isDisable());
                view[0].setOrderAsker(new OrderFlow.Asker() {
                    @Override public boolean confirm(String title, String text) { return true; }
                    @Override public Optional<OrderChange> change(BrokerOrder order) { return Optional.empty(); }
                });
                ((Button) view[0].lookup("#order-ask")).fire();
                ((TextField) view[0].lookup("#order-quantity")).setText("20");
                ((Button) view[0].lookup("#order-costs-request")).fire();
                return null;
            });
            awaitTrue(() -> ((Label) view[0].lookup("#order-costs")).getText().contains("3,90"));
            onFx(() -> {
                ((Button) view[0].lookup("#order-send")).fire();
                return null;
            });
            awaitTrue(() -> ((Label) view[0].lookup("#order-status")).getText().startsWith("Order angenommen"));
            assertEquals(before + 1, account.orders(TradingFixtures.ACCOUNT).size());
            onFx(() -> {
                UiPreview.write(view[0], "order-sent-demo.png");
                return null;
            });
        } finally {
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (connection[0] != null) connection[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            Platform.exit();
        }
    }

    private static Optional<MarketDataSnapshot.Quote> quote(String price) {
        return Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.ONE, Instant.EPOCH));
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(50);
        }
        fail("Condition not met within timeout.");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
