package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Heute" is a chart of the last trading day whenever nobody trades: at night, on a Sunday, on a
 * holiday. The test runs at any time of any day, so its market trades on none of the last two.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartTradingDayTest {
    private static final Instrument SHARE = new Instrument("DEMO", "Demo US Corp", "", "USD", "US0000000001", "DEMO01",
            BigDecimal.ONE, List.of("NYS"), "DMU", "Aktie");
    private static final Listing NEW_YORK = new Listing(new ListingId("DEMO.NYS"), "DEMO", "NYS", "NYSE", "USD", BigDecimal.ONE);
    private static final Listing ELSEWHERE = new Listing(new ListingId("DEMO.ZZZ"), "DEMO", "ZZZ", "Irgendwo", "USD", BigDecimal.ONE);
    private static final ZoneId ZONE = ZoneId.of("America/New_York");

    @Test void showsTheLastDayWithPricesAsAWholeAndNamesIt() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        // The last day with prices lies two trading days back: the calendar's day is empty, as on an unknown holiday.
        VenueHours hours = VenueHours.of(SHARE, NEW_YORK);
        LocalDate day = hours.before(hours.before(hours.dayAt(Instant.now())));
        List<Candle> market = new CopyOnWriteArrayList<>(session(day));
        List<Runnable> updates = new CopyOnWriteArrayList<>();
        List<HistoryRequest> asked = new CopyOnWriteArrayList<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                Instant start = request.startInstant(ZoneId.systemDefault());
                return new HistoricalDataSnapshot(listing, request.period(), market.stream().filter(candle -> !candle.time().isBefore(start)).toList(), null, null);
            }

            @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                    java.util.function.Consumer<HistoricalDataSnapshot> onSnapshot, java.util.function.Consumer<Throwable> onError) {
                asked.add(request);
                updates.add(() -> onSnapshot.accept(load(listing, request)));
                updates.getLast().run();
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(SHARE), instrument -> List.of(NEW_YORK, ELSEWHERE), history,
                listing -> null, List::of);
        HistoricalChartView[] view = new HistoricalChartView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(connected());
                connection[0].connect();
                view[0] = new HistoricalChartView(overview, connection[0]);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 1100, 700));
                stage[0].show();
                return null;
            });
            await(() -> onFx(() -> connection[0].state() == ConnectionController.State.CONNECTED), "connected");
            onFx(() -> { view[0].showSelection(SHARE, NEW_YORK); return null; });
            CandleChart chart = onFx(() -> (CandleChart) view[0].lookup("#chart-plot"));
            await(() -> onFx(() -> !chart.candles().isEmpty()), "candles of the last day with prices");

            assertEquals(day, onFx(() -> chart.candles().getFirst().time()).atZone(ZONE).toLocalDate());
            assertEquals(day, onFx(() -> chart.candles().getLast().time()).atZone(ZONE).toLocalDate());
            // Over the holidays the day lies beyond what is served in minutes: then one request more.
            boolean served = Duration.between(market.getFirst().time(), Instant.now()).compareTo(Duration.ofHours(4 * 24 + 20)) < 0;
            assertTrue(asked.size() >= 2 && asked.size() <= (served ? 3 : 4), "a few steps back, not one request per day: " + asked);
            // The finished day is seen as a whole, with the trading before and after it on a faint band.
            assertEquals(market.size(), (int) onFx(() -> chart.visibleSlots()));
            assertEquals(2, (int) onFx(() -> bands(chart)));
            String expected = DateTimeFormatter.ofPattern("EE dd.MM.", Locale.GERMAN).format(day);
            Label title = onFx(() -> (Label) view[0].lookup("#chart-day"));
            assertEquals(expected, onFx(title::getText));
            assertTrue(onFx(title::isVisible));

            // A trade after all of that still belongs to the day and does not push its first minute out of the picture.
            Candle last = market.getLast();
            market.add(new Candle(last.time().plusSeconds(60), last.close(), last.close(), last.close(), last.close(), 100L));
            updates.getLast().run();
            await(() -> onFx(() -> chart.candles().size()) == market.size(), "the late trade");
            assertEquals(0, (int) onFx(chart::firstVisible));
            assertEquals(market.size(), (int) onFx(chart::visibleSlots));

            // After zooming in, a double click shows the whole day again.
            onFx(() -> { chart.zoomTime(true, 0.5); return null; });
            assertTrue(onFx(chart::visibleSlots) < market.size());
            onFx(() -> { chart.resetView(); return null; });
            assertEquals(market.size(), (int) onFx(chart::visibleSlots));

            // A venue whose hours nobody knows finds the same day from its candles, without bands.
            asked.clear();
            onFx(() -> { view[0].showSelection(SHARE, ELSEWHERE); return null; });
            await(() -> onFx(() -> !chart.candles().isEmpty()) && !asked.isEmpty(), "candles at the other venue");
            assertEquals(day, onFx(() -> chart.candles().getLast().time()).atZone(ZONE).toLocalDate());
            assertEquals(0, (int) onFx(() -> bands(chart)));
            assertTrue(asked.size() <= 4, "" + asked);

            // The shortest line of the multi-timeframe view is that day as well.
            MultiTimeframeView frames = onFx(() -> new MultiTimeframeView(overview, connection[0]));
            onFx(() -> { frames.show(SHARE, NEW_YORK); return null; });
            await(() -> onFx(() -> frames.presentation().items().stream().anyMatch(item -> item.toString().contains("1T"))), "the line of the last trading day");
            onFx(() -> { frames.close(); return null; });

            // Another range has no day to name.
            onFx(() -> { view[0].applySettings(new com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings(
                    com.aresstack.aitrader.domain.ChartRange.SEVEN_DAYS, AggregationPeriod.FIFTEEN_MINUTES,
                    com.aresstack.aitrader.domain.ChartStyle.CANDLESTICK, true, List.of(), List.of())); return null; });
            await(() -> onFx(() -> title.getText().isEmpty() && !title.isVisible()), "no day beside the price of a week");
            await(() -> onFx(() -> !chart.candles().isEmpty()), "candles of a week");
            assertFalse(onFx(title::isVisible), "candles do not bring the day back");
        } finally {
            onFx(() -> { if (view[0] != null) view[0].close(); if (stage[0] != null) stage[0].close(); return null; });
            Platform.exit();
        }
    }

    /** One minute candles from two hours before the open until an hour after the close. */
    private static List<Candle> session(LocalDate day) {
        List<Candle> candles = new ArrayList<>();
        Instant start = day.atTime(7, 30).atZone(ZONE).toInstant();
        for (int i = 0; i < 570; i++) {
            BigDecimal price = BigDecimal.valueOf(10_000 + Math.round(120 * Math.sin(i / 40.0)), 2);
            candles.add(new Candle(start.plusSeconds(60L * i), price, price.add(new BigDecimal("0.05")), price.subtract(new BigDecimal("0.05")), price, 100L));
        }
        return candles;
    }

    private static int bands(CandleChart chart) throws Exception {
        var method = CandleChart.class.getDeclaredMethod("hourBands");
        method.setAccessible(true);
        return ((List<?>) method.invoke(chart)).size();
    }

    private static BrokerSessionPort connected() {
        return new BrokerSessionPort() {
            private boolean on;
            @Override public void connect() { on = true; }
            @Override public boolean isConnected() { return on; }
            @Override public void close() { on = false; }
        };
    }

    private interface Check {
        boolean holds() throws Exception;
    }

    private static void await(Check check, String what) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < end) {
            if (check.holds()) return;
            Thread.sleep(20);
        }
        throw new AssertionError("not reached: " + what);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
