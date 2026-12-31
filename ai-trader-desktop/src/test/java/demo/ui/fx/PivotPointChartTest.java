package demo.ui.fx;

import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** A chart of today alone holds no day before it: the pivot points fetch the daily candles themselves, once. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PivotPointChartTest {
    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final Listing LISTING = new Listing(new ListingId("SYN.XETR"), "SYN", "XETR", "Xetra", "EUR", BigDecimal.ONE);

    @Test void aChartOfTodayGetsItsLevelsFromTheDailyCandles() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        ZonedDateTime today = LocalDate.now(ZONE).atTime(9, 0).atZone(ZONE);
        CountDownLatch subscribed = new CountDownLatch(1);
        CountDownLatch loaded = new CountDownLatch(1);
        List<Consumer<HistoricalDataSnapshot>> callbacks = new CopyOnWriteArrayList<>();
        List<HistoryRequest> dailyRequests = new CopyOnWriteArrayList<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                // The trend in words reads its years of its own; this is about the days before today.
                if (request.startDate().isAfter(today.toLocalDate().minusMonths(6))) {
                    dailyRequests.add(request);
                    loaded.countDown();
                }
                // The trading day before: high 110, low 98, close 105; today's own candle must not count.
                return new HistoricalDataSnapshot(listing, AggregationPeriod.ONE_DAY, List.of(
                        candle(today.minusDays(4).withHour(0), 300, 200, 250),
                        candle(today.minusDays(3).withHour(0), 110, 98, 105),
                        candle(today.withHour(0), 900, 1, 500)), null, null);
            }
            @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                callbacks.add(onSnapshot);
                subscribed.countDown();
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> Collections.emptyList(),
                instrument -> Collections.emptyList(), history, listing -> null, Collections::emptyList);
        BrokerSessionPort broker = new BrokerSessionPort() {
            private volatile boolean online;

            @Override public void connect() { online = true; }
            @Override public boolean isConnected() { return online; }
            @Override public void close() { online = false; }
        };
        HistoricalChartView[] view = new HistoricalChartView[2];
        Stage[] stage = new Stage[2];
        try {
            ConnectionController connection = onFx(() -> {
                ConnectionController created = new ConnectionController(broker);
                created.connect();
                return created;
            });
            await(() -> onFx(connection::state) == ConnectionController.State.CONNECTED ? Boolean.TRUE : null);
            onFx(() -> {
                view[0] = new HistoricalChartView(overview, connection);
                stage[0] = new Stage();
                Scene scene = new Scene(view[0], 900, 600);
                Theme.DARK.apply(scene);
                stage[0].setScene(scene);
                stage[0].show();
                view[0].applySettings(new PanelSettings.ChartSettings(ChartRange.DEFAULT, AggregationPeriod.FIVE_MINUTES,
                        ChartStyle.CANDLESTICK, true, List.of(new PanelSettings.OverlaySpec("PIVOT_POINTS", Map.of())), List.of()));
                view[0].openEntry(new WatchlistEntry("Synthetik", LISTING));
                return null;
            });
            assertTrue(subscribed.await(60, TimeUnit.SECONDS));
            List<Candle> candles = new ArrayList<>();
            for (int i = 0; i < 40; i++) candles.add(candle(today.plusMinutes(5L * i), 106 + i % 3, 103, 104 + i % 2));
            HistoricalDataSnapshot snapshot = new HistoricalDataSnapshot(LISTING, AggregationPeriod.FIVE_MINUTES, candles, null, null);
            onFx(() -> { callbacks.get(callbacks.size() - 1).accept(snapshot); return null; });
            assertTrue(loaded.await(60, TimeUnit.SECONDS), "the daily candles are asked for");
            CandleChart chart = onFx(() -> (CandleChart) view[0].lookup("#chart-plot"));
            double pivot = (110 + 98 + 105) / 3.0;
            IndicatorResult result = await(() -> onFx(chart::indicators).stream().findFirst()
                    .filter(found -> !Double.isNaN(found.line("pivot").orElseThrow().at(0))).orElse(null));
            assertEquals(pivot, result.line("pivot").orElseThrow().at(39), 1e-9);
            assertEquals(2 * pivot - 98, result.line("r1").orElseThrow().at(0), 1e-9);
            assertEquals(pivot - 12, result.line("s2").orElseThrow().at(0), 1e-9);
            // The trend in words asks for the closes of eight years, once as well; what the levels need comes without waiting for them.
            LocalDate year = today.toLocalDate().minusYears(1);
            List<HistoryRequest> asked = dailyRequests.stream().filter(request -> request.startDate().isAfter(year)).toList();
            assertEquals(AggregationPeriod.ONE_DAY, asked.getFirst().period());
            assertTrue(asked.getFirst().startDate().isBefore(today.toLocalDate().minusDays(7)), "far enough back for holidays");
            // Further lists of the same day do not ask again.
            onFx(() -> { callbacks.get(callbacks.size() - 1).accept(snapshot); return null; });
            await(() -> onFx(chart::indicators).isEmpty() ? null : Boolean.TRUE);
            assertEquals(1, dailyRequests.stream().filter(request -> request.startDate().isAfter(year)).count());
            // A second chart of the same security takes the days that were read for the trend: nothing is asked for again.
            await(() -> onFx(() -> view[0].trend().readings()).isEmpty() ? null : Boolean.TRUE);
            int streams = callbacks.size();
            onFx(() -> {
                view[1] = new HistoricalChartView(overview, connection);
                stage[1] = new Stage();
                stage[1].setScene(new Scene(view[1], 900, 600));
                stage[1].show();
                view[1].applySettings(view[0].settings());
                view[1].openEntry(new WatchlistEntry("Synthetik", LISTING));
                return null;
            });
            await(() -> callbacks.size() > streams ? Boolean.TRUE : null);
            onFx(() -> { callbacks.get(callbacks.size() - 1).accept(snapshot); return null; });
            CandleChart second = onFx(() -> (CandleChart) view[1].lookup("#chart-plot"));
            assertEquals(pivot, await(() -> onFx(second::indicators).stream().findFirst()
                    .filter(found -> !Double.isNaN(found.line("pivot").orElseThrow().at(0))).orElse(null)).line("pivot").orElseThrow().at(39), 1e-9);
            assertEquals(2, dailyRequests.size(), () -> "asked " + dailyRequests);
            onFx(() -> { view[0].applyCss(); view[0].layout(); UiPreview.write(view[0], "chart-pivot-points-dark.png"); return null; });
        } finally {
            onFx(() -> {
                for (HistoricalChartView one : view) if (one != null) one.close();
                for (Stage one : stage) if (one != null) one.close();
                return null;
            });
        }
    }

    private static Candle candle(ZonedDateTime time, double high, double low, double close) {
        return new Candle(time.toInstant(), BigDecimal.valueOf(close), BigDecimal.valueOf(high), BigDecimal.valueOf(low),
                BigDecimal.valueOf(close), 1_000);
    }

    private static <T> T await(Callable<T> probe) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (true) {
            T value = probe.call();
            if (value != null) return value;
            if (System.currentTimeMillis() > deadline) throw new AssertionError("condition not met in time");
            Thread.sleep(50);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
