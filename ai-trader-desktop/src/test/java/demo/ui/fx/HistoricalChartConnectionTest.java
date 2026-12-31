package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A chart keeps its last state when the connection goes and catches up when it is back; its
 * header shows the newest price it knows, also where the market-data stream has fallen behind.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HistoricalChartConnectionTest {
    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.DAYS).plus(9, ChronoUnit.HOURS);
    private static final Listing LISTING = new Listing(new ListingId("SYN.XETR"), "SYN", "XETR", "Xetra", "EUR", BigDecimal.ONE);

    @Test void keepsTheCandlesWithoutTheConnectionAndCatchesUpAfterwards() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        List<Consumer<HistoricalDataSnapshot>> histories = new CopyOnWriteArrayList<>();
        List<Consumer<MarketDataSnapshot>> quotes = new CopyOnWriteArrayList<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }
            @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                histories.add(onSnapshot);
                return () -> { };
            }
        };
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing listing) { return null; }
            @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                quotes.add(onSnapshot);
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> Collections.emptyList(),
                instrument -> Collections.emptyList(), history, marketData, Collections::emptyList);
        AtomicBoolean online = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { online.set(true); }
            @Override public boolean isConnected() { return online.get(); }
            @Override public void close() { online.set(false); }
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
                connection[0].connect();
                return null;
            });
            await(() -> connection[0].state() == ConnectionController.State.CONNECTED, "connected");
            onFx(() -> { view[0].openEntry(new WatchlistEntry("Synthetik", LISTING)); return null; });
            await(() -> histories.size() == 1 && quotes.size() == 1, "history and quotes requested");
            CandleChart chart = onFx(() -> (CandleChart) view[0].lookup("#chart-plot"));
            Label price = onFx(() -> (Label) view[0].lookup("#chart-price"));
            Label change = onFx(() -> (Label) view[0].lookup("#chart-change"));
            Label status = onFx(() -> (Label) view[0].lookup("#chart-status"));

            onFx(() -> { histories.get(0).accept(snapshot(30)); return null; });
            assertEquals(minute(29), onFx(() -> chart.visibleCandles().getLast().time()));
            // The market-data stream still calls a trade of an earlier day its last one.
            onFx(() -> { quotes.get(0).accept(quote("95.00", START.minus(5, ChronoUnit.DAYS))); return null; });
            assertEquals("100,10 EUR", onFx(price::getText), "the close of the last candle is the newer price");
            assertEquals("5,37 %", onFx(change::getText), "against the trade of the earlier day; the sign is the round arrow");
            assertTrue(onFx(() -> change.getParent().getStyleClass().contains("up")));
            // A trade after the last candle is the price again.
            onFx(() -> { quotes.get(0).accept(quote("101.00", START.plusSeconds(29 * 60 + 30))); return null; });
            assertEquals("101,00 EUR", onFx(price::getText));
            // In the evening the day is over: then the daily candles are asked first, which this market does not have.
            await(() -> change.getText().equals("1,00 %"), "against the previous close");

            onFx(() -> { connection[0].disconnect(); return null; });
            await(() -> connection[0].state() == ConnectionController.State.DISCONNECTED, "disconnected");
            assertEquals(minute(29), onFx(() -> chart.visibleCandles().getLast().time()), "the chart stays as it was");
            assertEquals("101,00 EUR", onFx(price::getText), "and so does its price");
            assertTrue(onFx(status::getText).startsWith("Stand ") && onFx(status::getText).endsWith(" · nicht verbunden"), onFx(status::getText));
            // What the ended session still delivers does not reach the chart.
            onFx(() -> { histories.get(0).accept(snapshot(31)); return null; });
            assertEquals(minute(29), onFx(() -> chart.visibleCandles().getLast().time()));

            onFx(() -> { connection[0].connect(); return null; });
            await(() -> connection[0].state() == ConnectionController.State.CONNECTED, "connected again");
            await(() -> histories.size() == 2 && quotes.size() == 2, "history and quotes requested again");
            assertEquals(minute(29), onFx(() -> chart.visibleCandles().getLast().time()), "nothing is cleared while the answer is on its way");
            assertEquals("101,00 EUR", onFx(price::getText));
            onFx(() -> { histories.get(1).accept(snapshot(45)); return null; });
            assertEquals(minute(44), onFx(() -> chart.visibleCandles().getLast().time()), "the missed candles are there");
            assertFalse(onFx(status::getText).contains("nicht verbunden"), onFx(status::getText));
            onFx(() -> { view[0].close(); stage[0].close(); connection[0].close(); return null; });
        } finally {
            Platform.exit();
        }
    }

    private static Instant minute(int index) {
        return START.plusSeconds(index * 60L);
    }

    private static MarketDataSnapshot quote(String price, Instant time) {
        return new MarketDataSnapshot(LISTING, "realtime",
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.TEN, time)), Optional.empty(), Optional.empty(),
                Optional.of(new BigDecimal("100.00")), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Instant.now());
    }

    private static HistoricalDataSnapshot snapshot(int minutes) {
        List<Candle> result = new ArrayList<>();
        for (int i = 0; i < minutes; i++) {
            BigDecimal open = new BigDecimal("100.00");
            result.add(new Candle(START.plusSeconds(i * 60L), open, open.add(BigDecimal.ONE),
                    open.subtract(BigDecimal.ONE), new BigDecimal("100.10"), 500));
        }
        return new HistoricalDataSnapshot(LISTING, AggregationPeriod.ONE_MINUTE, result, null, null);
    }

    private static void await(Callable<Boolean> condition, String what) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!onFx(condition)) {
            if (System.nanoTime() > end) fail("Timed out: " + what);
            Thread.sleep(20);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
