package demo.ui.fx;

import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.HorizontalLineTool;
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
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.JsonDrawingStore;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Drawings are stored per instrument and venue and come back on reopening and after a restart. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartDrawingPersistenceTest {
    @Test void restoresDrawingsOnReopenAndAfterRestart(@TempDir Path directory) throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Path file = directory.resolve("drawings.json");
        Map<String, List<Consumer<HistoricalDataSnapshot>>> callbacks = new ConcurrentHashMap<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }
            @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                callbacks.computeIfAbsent(listing.instrumentId(), id -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(onSnapshot);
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
        Listing first = new Listing(new ListingId("A.TEST"), "A", "TEST", "Test", "EUR", BigDecimal.ONE);
        Listing second = new Listing(new ListingId("B.TEST"), "B", "TEST", "Test", "EUR", BigDecimal.ONE);
        HistoricalChartView[] view = new HistoricalChartView[2];
        JsonDrawingStore store = new JsonDrawingStore(file);
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new HistoricalChartView(overview, connection[0], store);
                view[1] = new HistoricalChartView(overview, connection[0], store);
                view[1].openEntry(new WatchlistEntry("A", first));
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 600));
                stage[0].show();
                view[0].openEntry(new WatchlistEntry("A", first));
                return null;
            });
            // Both charts show it, and which of them asks first is up to their threads.
            deliver(callbacks, first, 2);
            double price = onFx(() -> {
                CandleChart chart = (CandleChart) view[0].getCenter();
                chart.layout();
                view[0].drawings().setActiveTool(view[0].drawings().tools().find(HorizontalLineTool.ID).orElseThrow());
                Node canvas = chart.getChildrenUnmodifiable().get(0);
                mouse(canvas, MouseEvent.MOUSE_PRESSED, 300, 150);
                mouse(canvas, MouseEvent.MOUSE_RELEASED, 300, 150);
                return view[0].drawings().drawings().get(0).anchor(0).price();
            });
            assertEquals(price, onFx(() -> view[1].drawings().drawings().get(0).anchor(0).price()),
                    "a second chart of the same instrument shows the new drawing at once");
            onFx(() -> { view[0].openEntry(new WatchlistEntry("B", second)); return null; });
            assertTrue(onFx(() -> view[0].drawings().drawings().isEmpty()), "other instrument has no drawings");
            onFx(() -> { view[0].openEntry(new WatchlistEntry("A", first)); return null; });
            assertEquals(price, onFx(() -> view[0].drawings().drawings().get(0).anchor(0).price()), "reopened");
            onFx(() -> { view[0].close(); view[1].close(); stage[0].close(); connection[0].close(); return null; });
            store.flush();
            // Saving runs off the FX thread; a fresh store reads the file like after a restart.
            long deadline = System.currentTimeMillis() + 60_000;
            List<com.aresstack.aitrader.analysis.drawing.Drawing> restored = List.of();
            while (restored.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
                try {
                    restored = new JsonDrawingStore(file).load(new DrawingScope("A", "TEST"));
                } catch (IllegalStateException partial) {
                    restored = List.of();
                }
            }
            assertEquals(1, restored.size());
            assertEquals(price, restored.get(0).anchor(0).price());
        } finally {
            Platform.exit();
        }
    }

    private static void deliver(Map<String, List<Consumer<HistoricalDataSnapshot>>> callbacks, Listing listing, int charts) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (callbacks.getOrDefault(listing.instrumentId(), List.of()).size() < charts && System.currentTimeMillis() < deadline) Thread.sleep(20);
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-12-14T08:00:00Z");
        for (int i = 0; i < 60; i++) {
            BigDecimal close = BigDecimal.valueOf(100 + Math.sin(i / 5.0) * 5);
            candles.add(new Candle(start.plusSeconds(300L * i), close, close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.ONE), close, BigDecimal.TEN));
        }
        callbacks.get(listing.instrumentId()).forEach(chart -> chart.accept(new HistoricalDataSnapshot(listing, AggregationPeriod.FIVE_MINUTES,
                candles, null, null)));
        onFx(() -> null);
    }

    private static void mouse(Node target, javafx.event.EventType<MouseEvent> type, double x, double y) {
        Event.fireEvent(target, new MouseEvent(type, x, y, x, y, MouseButton.PRIMARY, 1,
                false, false, false, false, type == MouseEvent.MOUSE_PRESSED, false, false, false, false, false, null));
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
