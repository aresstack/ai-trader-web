package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartAutoSelectionTest {
    @Test void automaticallySelectsMatchingInstrumentAndPreferredExchange() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        CountDownLatch subscribed = new CountDownLatch(1);
        Instrument other = new Instrument("OTHER", "Other", "", "", "", "OTHER", null, Collections.emptyList());
        Instrument exact = new Instrument("SYNTH", "Synthetic", "", "", "", "WKN123", null,
                Arrays.asList("IX", "FRA"));
        String preferred = SelectionDefaults.preferredExchange();
        String otherCode = preferred.equalsIgnoreCase("IX") ? "ALT" : "IX";
        String chosenCode = preferred.trim().isEmpty() ? "FRA" : preferred;
        Listing ix = new Listing(new ListingId("SYNTH." + otherCode), "SYNTH", otherCode, "", "", null);
        Listing fra = new Listing(new ListingId("SYNTH." + chosenCode), "SYNTH", chosenCode, "", "", null);
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }
            @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                subscribed.countDown();
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> Arrays.asList(other, exact),
                instrument -> Arrays.asList(ix, fra), history, listing -> null, Collections::emptyList);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        HistoricalChartView[] view = new HistoricalChartView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new HistoricalChartView(overview, connection[0]);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 600));
                stage[0].show();
                ((TextField) view[0].lookup("#chart-query")).setText("wkn123");
                ((Button) view[0].lookup("#chart-search")).fire();
                return null;
            });
            assertTrue(subscribed.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                assertSame(exact, ((ComboBox<?>) view[0].lookup("#chart-instruments")).getValue());
                assertSame(preferred.trim().isEmpty() ? ix : fra, ((ComboBox<?>) view[0].lookup("#chart-listings")).getValue());
                OrderPreparationView order = new OrderPreparationView(overview, connection[0]);
                stage[0].getScene().setRoot(order);
                order.openEntry(new com.aresstack.aitrader.domain.WatchlistEntry("Synthetic", fra));
                ((TextField) order.lookup("#order-quantity")).setText("1");
                ((Button) order.lookup("#order-preview")).fire();
                javafx.scene.control.Label review = (javafx.scene.control.Label) order.lookup("#order-review");
                assertTrue(review.isVisible());
                assertTrue(review.getText().contains("Synthetic"));
                assertTrue(review.getText().contains("Menge: 1"));
                ((TextField) order.lookup("#order-quantity")).setText("2");
                assertFalse(review.isVisible());
                order.close();
                view[0].close();
                stage[0].close();
                connection[0].close();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
