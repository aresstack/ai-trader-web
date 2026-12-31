package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HistoricalChartInteractionTest {
    @Test void ignoresStaleHistoryAndClosesSubscriptions() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        CountDownLatch subscribed = new CountDownLatch(2);
        CountDownLatch firstSubscribed = new CountDownLatch(1);
        CountDownLatch released = new CountDownLatch(2);
        List<Consumer<HistoricalDataSnapshot>> callbacks = new CopyOnWriteArrayList<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }
            @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                callbacks.add(onSnapshot);
                firstSubscribed.countDown();
                subscribed.countDown();
                return released::countDown;
            }
        };
        MarketOverview overview = new MarketOverview(query -> Collections.emptyList(),
                instrument -> Collections.emptyList(), history, listing -> null, Collections::emptyList);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        Listing first = new Listing(new ListingId("A.TEST"), "A", "TEST", "Test", "EUR", BigDecimal.ONE);
        Listing second = new Listing(new ListingId("B.TEST"), "B", "TEST", "Test", "EUR", BigDecimal.ONE);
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
                view[0].openEntry(new WatchlistEntry("A", first));
                return null;
            });
            assertTrue(firstSubscribed.await(60, TimeUnit.SECONDS));
            onFx(() -> { view[0].openEntry(new WatchlistEntry("B", second)); return null; });
            assertTrue(subscribed.await(60, TimeUnit.SECONDS));
            Candle candle = new Candle(Instant.ofEpochMilli(1000), BigDecimal.ONE, BigDecimal.TEN,
                    BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE);
            // Enough candles to be read; fewer would make the chart ask for the day before as well.
            java.util.List<Candle> day = new java.util.ArrayList<>();
            for (int i = 0; i < 20; i++) day.add(new Candle(Instant.ofEpochSecond(300L * i), BigDecimal.ONE, BigDecimal.TEN,
                    BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE));
            callbacks.get(1).accept(new HistoricalDataSnapshot(second, AggregationPeriod.FIVE_MINUTES, day, null, null));
            callbacks.get(0).accept(new HistoricalDataSnapshot(first, AggregationPeriod.FIVE_MINUTES,
                    Collections.singletonList(candle), null, null));
            String status = onFx(() -> ((Label) view[0].lookup("#chart-status")).getText());
            assertTrue(status.startsWith("20 Kerzen"), status);
            onFx(() -> { view[0].close(); stage[0].close(); connection[0].close(); return null; });
            assertTrue(released.await(60, TimeUnit.SECONDS));
        } finally {
            Platform.exit();
        }
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
