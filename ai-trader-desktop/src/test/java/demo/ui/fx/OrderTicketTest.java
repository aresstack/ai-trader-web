package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OrderTicketTest {
    @Test void adoptsQuotesEstimatesValueAndWarnsAboutCash() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Listing listing = new Listing(new ListingId("SYN.TST"), "SYN", "TST", "Testbörse", "EUR", BigDecimal.ONE);
        MarketDataSnapshot snapshot = new MarketDataSnapshot(listing, "realtime", quote("10.1"), quote("10"),
                quote("10.2"), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Instant.EPOCH);
        Listing abroad = new Listing(new ListingId("SYN.NYS"), "SYN", "NYS", "New York", "USD", BigDecimal.ONE);
        LocalDate day = LocalDate.now();
        // One euro is 1.25 dollars.
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(day),
                Map.of("USD", new double[]{1.25}))), Clock.systemUTC(), Runnable::run);
        CountDownLatch subscribed = new CountDownLatch(1);
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { return snapshot; }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot,
                                                    Consumer<Throwable> onError) {
                onSnapshot.accept(snapshot);
                subscribed.countDown();
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(),
                null, marketData, List::of);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        var cash = FXCollections.observableArrayList(new AccountCash("EUR", new BigDecimal("100")));
        OrderPreparationView[] view = new OrderPreparationView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new OrderPreparationView(overview, connection[0], cash);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 650));
                stage[0].show();
                ((Button) view[0].lookup("#order-preview")).fire();
                assertEquals("Zuerst ein Wertpapier auswählen.", ((Label) view[0].lookup("#order-status")).getText());
                view[0].openEntry(new WatchlistEntry("Synthetic AG", listing));
                return null;
            });
            assertTrue(subscribed.await(60, TimeUnit.SECONDS));
            awaitTrue(() -> !((Button) view[0].lookup("#order-ask")).isDisable());
            onFx(() -> {
                assertEquals("Order – Synthetic AG", view[0].titleProperty().getValue());
                ((Button) view[0].lookup("#order-ask")).fire();
                assertEquals("LIMIT", ((ComboBox<?>) view[0].lookup("#order-type")).getValue().toString());
                assertEquals("10,20", ((TextField) view[0].lookup("#order-limit")).getText());
                ((TextField) view[0].lookup("#order-quantity")).setText("20");
                String estimate = ((Label) view[0].lookup("#order-estimate")).getText();
                assertTrue(estimate.contains("204,00 EUR"), estimate);
                ((Button) view[0].lookup("#order-preview")).fire();
                String review = ((Label) view[0].lookup("#order-review")).getText();
                assertTrue(review.contains("übersteigt das verfügbare Guthaben"), review);
                assertTrue(review.contains("sofortige Ausführung"), review);
                ((ToggleButton) view[0].lookup("#order-sell")).fire();
                assertFalse(((Label) view[0].lookup("#order-review")).isVisible(), "stale review must disappear");
                ((Button) view[0].lookup("#order-preview")).fire();
                String sellReview = ((Label) view[0].lookup("#order-review")).getText();
                assertTrue(sellReview.startsWith("Unverbindlicher Entwurf"), sellReview);
                assertTrue(sellReview.contains("Verkauf"), sellReview);
                assertFalse(sellReview.contains("Guthaben"), sellReview);
                ((Button) view[0].lookup("#order-costs-request")).fire();
                return null;
            });
            awaitTrue(() -> ((Label) view[0].lookup("#order-costs")).isVisible());
            onFx(() -> {
                String costs = ((Label) view[0].lookup("#order-costs")).getText();
                assertTrue(costs.startsWith("Keine Kostenauskunft"), costs);
                ((TextField) view[0].lookup("#order-quantity")).setText("21");
                return null;
            });
            awaitTrue(() -> ((Label) view[0].lookup("#order-costs")).getText().contains("verworfen"));
            onFx(() -> {
                UiPreview.write(view[0], "order.png");
                view[0].attachRates(rates);
                view[0].openEntry(new WatchlistEntry("Synthetic AG", abroad));
                return null;
            });
            awaitTrue(() -> !((Button) view[0].lookup("#order-ask")).isDisable());
            onFx(() -> {
                ((ToggleButton) view[0].lookup("#order-buy")).fire();
                ((Button) view[0].lookup("#order-ask")).fire();
                ((TextField) view[0].lookup("#order-quantity")).setText("10");
                assertEquals("Kurswert ca. 102,00 USD, rund 81,60 EUR (ohne Kosten und Steuern)", ((Label) view[0].lookup("#order-estimate")).getText());
                ((Button) view[0].lookup("#order-preview")).fire();
                String review = ((Label) view[0].lookup("#order-review")).getText();
                assertTrue(review.contains("Kurswert ca.: 102,00 USD, rund 81,60 EUR"), review);
                assertFalse(review.contains("Guthaben"), "a hundred euros are enough: " + review);
                ((TextField) view[0].lookup("#order-quantity")).setText("20");
                ((Button) view[0].lookup("#order-preview")).fire();
                review = ((Label) view[0].lookup("#order-review")).getText();
                assertTrue(review.contains("übersteigt das verfügbare Guthaben"), review);
                UiPreview.write(view[0], "order-dollars.png");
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
