package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.ChartMemory;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** A chart window restored before the login shows what a chart of its listing showed last. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HistoricalChartMemoryTest {
    private static final Instant START = Instant.parse("2026-12-23T08:00:00Z");
    private static final Listing LISTING = new Listing(new ListingId("SYN.XETR"), "SYN", "XETR", "Xetra", "EUR", BigDecimal.ONE);

    @Test void showsTheRememberedCandlesUntilTheConnectionBringsTheCurrentOnes(@TempDir Path home) throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        ChartMemory.get().install(home);
        List<Consumer<HistoricalDataSnapshot>> histories = new CopyOnWriteArrayList<>();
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
        MarketOverview overview = new MarketOverview(query -> Collections.emptyList(),
                instrument -> Collections.emptyList(), history, listing -> null, Collections::emptyList);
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
                return null;
            });
            CandleChart chart = onFx(() -> (CandleChart) view[0].lookup("#chart-plot"));
            Label price = onFx(() -> (Label) view[0].lookup("#chart-price"));
            Label status = onFx(() -> (Label) view[0].lookup("#chart-status"));
            assertFalse(onFx(() -> view[0].showRemembered("SYN.XETR")), "nothing remembered yet");
            assertTrue(onFx(() -> chart.visibleCandles().isEmpty()));

            ChartMemory.get().remember(new ChartMemory.State(LISTING, "Synthetik  SYN", ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD,
                    null, candles(30, "100.10"), START.plusSeconds(1800)));
            flush();
            assertTrue(onFx(() -> view[0].showRemembered("SYN.XETR")));
            Label change = onFx(() -> (Label) view[0].lookup("#chart-change"));
            assertFalse(onFx(() -> change.getParent().isVisible()), "no reference price was kept: no sign rather than a guessed one");
            // Kept with the price the change was measured against, the state shows its change without a connection.
            ChartMemory.get().remember(new ChartMemory.State(LISTING, "Synthetik  SYN", ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD,
                    null, candles(30, "100.10"), START.plusSeconds(1800), new java.math.BigDecimal("101.00"), null));
            flush();
            assertTrue(onFx(() -> view[0].showRemembered("SYN.XETR")));
            assertEquals("0,89 %", onFx(change::getText));
            assertTrue(onFx(() -> change.getParent().isVisible() && change.getParent().getStyleClass().contains("down")));
            assertEquals(START.plusSeconds(29 * 60), onFx(() -> chart.visibleCandles().getLast().time()));
            assertEquals("100,10 EUR", onFx(price::getText), "the close of the last remembered candle");
            assertTrue(onFx(status::getText).startsWith("Stand 23.12.2026 "), onFx(status::getText));
            assertEquals("Synthetik  SYN", onFx(() -> view[0].titleProperty().getValue()));

            // The login is done and the window's instrument is known again: nothing is cleared meanwhile.
            onFx(() -> { view[0].openEntry(new WatchlistEntry("Synthetik", LISTING)); return null; });
            await(() -> histories.size() == 1, "history requested");
            assertEquals(START.plusSeconds(29 * 60), onFx(() -> chart.visibleCandles().getLast().time()), "the remembered candles stay");
            assertEquals("100,10 EUR", onFx(price::getText));
            Instant today = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS);
            List<Candle> current = new ArrayList<>();
            for (int i = 19; i >= 0; i--) current.add(candle(today.minusSeconds(i * 60L), "101.50"));
            onFx(() -> { histories.get(0).accept(new HistoricalDataSnapshot(LISTING, AggregationPeriod.ONE_MINUTE, current, null, null)); return null; });
            assertEquals(today, onFx(() -> chart.visibleCandles().getLast().time()), "the provider's candles replace them");
            assertFalse(onFx(status::getText).contains("nicht verbunden"), onFx(status::getText));

            // What the chart shows now is remembered for the next start.
            onFx(() -> { view[0].close(); stage[0].close(); connection[0].close(); return null; });
            flush();
            assertEquals(today, ChartMemory.get().recall("SYN.XETR", ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD)
                    .orElseThrow().candles().getLast().time());
            assertEquals(new java.math.BigDecimal("101.00"), ChartMemory.get().recall("SYN.XETR", ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD)
                    .orElseThrow().reference(), "the reference price is kept until the stream names a new one");
        } finally {
            ChartMemory.get().install(null);
            Platform.exit();
        }
    }

    private static void flush() throws Exception {
        var method = ChartMemory.class.getDeclaredMethod("flush");
        method.setAccessible(true);
        method.invoke(ChartMemory.get());
    }

    private static Candle candle(Instant time, String close) {
        BigDecimal open = new BigDecimal("100.00");
        return new Candle(time, open, new BigDecimal("102.00"), new BigDecimal("99.00"), new BigDecimal(close), 500);
    }

    private static List<Candle> candles(int minutes, String close) {
        List<Candle> result = new ArrayList<>();
        for (int i = 0; i < minutes; i++) result.add(candle(START.plusSeconds(i * 60L), close));
        return result;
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
