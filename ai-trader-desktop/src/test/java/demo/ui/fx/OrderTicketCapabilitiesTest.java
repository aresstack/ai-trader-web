package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.adapter.demo.DemoOrderCapabilities;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OrderTicketCapabilitiesTest {
    @Test void offersVenueFormsAndShowsConditionalFieldsOnlyWhenNeeded() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Listing xetra = new Listing(new ListingId("SYN.XETRA"), "SYN", "XETRA", "Xetra", "EUR", BigDecimal.ONE);
        Listing otc = new Listing(new ListingId("SYN.OTC"), "SYN", "OTC", "Außerbörslich", "EUR", BigDecimal.ONE);
        Listing unknown = new Listing(new ListingId("SYN.ELSE"), "SYN", "ELSE", "Anderswo", "EUR", BigDecimal.ONE);
        CountDownLatch subscribed = new CountDownLatch(1);
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { return snapshot(value); }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot,
                                                    Consumer<Throwable> onError) {
                onSnapshot.accept(snapshot(value));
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
        OrderPreparationView[] view = new OrderPreparationView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new OrderPreparationView(overview, connection[0], FXCollections.observableArrayList(),
                        new DemoOrderCapabilities());
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 750));
                stage[0].show();
                view[0].openEntry(new WatchlistEntry("Synthetic AG", xetra));
                return null;
            });
            assertTrue(subscribed.await(60, TimeUnit.SECONDS));
            awaitTrue(() -> view[0].capabilities().known());
            onFx(() -> {
                ComboBox<?> type = (ComboBox<?>) view[0].lookup("#order-type");
                assertEquals(6, type.getItems().size(), "every form at the synthetic exchange");
                assertTrue(label(view[0]).startsWith("Demo-Ordermöglichkeiten"), label(view[0]));
                assertFalse(shown(view[0], "#order-limit"), "market needs no limit");
                assertFalse(shown(view[0], "#order-trailing"));
                assertTrue(shown(view[0], "#order-restriction"));
                select(type, "TRAILING_STOP");
                assertTrue(shown(view[0], "#order-trailing"));
                assertFalse(shown(view[0], "#order-stop"));
                assertFalse(shown(view[0], "#order-restriction"), "restrictions only for market and limit");
                ((ToggleButton) view[0].lookup("#order-sell")).fire();
                ((TextField) view[0].lookup("#order-quantity")).setText("10");
                ((TextField) view[0].lookup("#order-trailing")).setText("5");
                ((Button) view[0].lookup("#order-preview")).fire();
                String review = ((Label) view[0].lookup("#order-review")).getText();
                assertTrue(review.contains("Trailing-Stop"), review);
                assertTrue(review.contains("Anfangs-Stopp ca.: 9,5"), review);
                assertFalse(review.contains("Nicht zulässig"), review);

                select(type, "LIMIT");
                ((ToggleButton) view[0].lookup("#order-buy")).fire();
                ((TextField) view[0].lookup("#order-limit")).setText("10");
                CheckBox followUp = (CheckBox) view[0].lookup("#order-follow-up");
                assertTrue(followUp.isVisible());
                assertFalse(shown(view[0], "#order-follow-up-type"));
                followUp.setSelected(true);
                select((ComboBox<?>) view[0].lookup("#order-follow-up-type"), "STOP");
                assertTrue(shown(view[0], "#order-follow-up-stop"));
                assertFalse(shown(view[0], "#order-follow-up-limit"));
                ((TextField) view[0].lookup("#order-follow-up-stop")).setText("9");
                ((Button) view[0].lookup("#order-preview")).fire();
                String chained = ((Label) view[0].lookup("#order-review")).getText();
                assertTrue(chained.contains("Folgeorder"), chained);
                assertTrue(chained.contains("Verkauf · Menge: 10 · Stop"), chained);
                UiPreview.write(view[0], "order-extended.png");
                select(type, "OCO");
                view[0].openEntry(new WatchlistEntry("Synthetic AG", xetra));
                return null;
            });
            awaitTrue(() -> view[0].capabilities().known()
                    && "OCO".equals(((ComboBox<?>) view[0].lookup("#order-type")).getValue().toString()));
            onFx(() -> {
                select((ComboBox<?>) view[0].lookup("#order-type"), "LIMIT");
                view[0].openEntry(new WatchlistEntry("Synthetic AG", otc));
                return null;
            });
            awaitTrue(() -> ((ComboBox<?>) view[0].lookup("#order-type")).getItems().size() == 2);
            onFx(() -> {
                assertEquals("LIMIT", ((ComboBox<?>) view[0].lookup("#order-type")).getValue().toString(),
                        "compatible selection is kept");
                assertFalse(((CheckBox) view[0].lookup("#order-follow-up")).isVisible());
                view[0].openEntry(new WatchlistEntry("Synthetic AG", unknown));
                return null;
            });
            awaitTrue(() -> label(view[0]).startsWith("Welche Ordertypen dieser Handelsplatz annimmt, ist nicht bekannt")
                    && ((ComboBox<?>) view[0].lookup("#order-type")).getItems().size() == 4);
            // An order prepared elsewhere arrives while the forms of its venue are still loading: it stays as prepared.
            onFx(() -> {
                select((ComboBox<?>) view[0].lookup("#order-type"), "MARKET");
                view[0].openEntry(new WatchlistEntry("Synthetic AG", xetra));
                view[0].applyDraft(OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, new BigDecimal("5"), new BigDecimal("10.2"), null, null);
                return null;
            });
            awaitTrue(() -> label(view[0]).startsWith("Demo-Ordermöglichkeiten"));
            onFx(() -> {
                assertEquals("LIMIT", ((ComboBox<?>) view[0].lookup("#order-type")).getValue().toString());
                assertEquals("10,20", ((TextField) view[0].lookup("#order-limit")).getText());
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

    private static String label(OrderPreparationView view) {
        return ((Label) view.lookup("#order-capabilities")).getText();
    }

    private static boolean shown(OrderPreparationView view, String id) {
        Node node = view.lookup(id);
        for (Node current = node; current != null && current != view; current = current.getParent()) {
            if (!current.isVisible()) return false;
        }
        return node != null;
    }

    @SuppressWarnings("unchecked")
    private static void select(ComboBox<?> box, String name) {
        Object item = box.getItems().stream().filter(value -> value.toString().equals(name)).findFirst().orElseThrow();
        ((ComboBox<Object>) box).setValue(item);
    }

    private static MarketDataSnapshot snapshot(Listing listing) {
        return new MarketDataSnapshot(listing, "realtime", quote("10.1"), quote("10"), quote("10.2"),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Instant.EPOCH);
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
