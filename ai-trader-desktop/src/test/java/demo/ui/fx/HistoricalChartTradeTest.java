package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.chart.TradeLayers;
import com.aresstack.aitrader.application.chart.TradeMarker;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.OrderDraft.Type;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuItem;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** The chart window follows activity changes and the three menu switches; nothing here edits orders. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HistoricalChartTradeTest {
    private static final Instant START = Instant.parse("2026-12-14T08:00:00Z");
    private static final Listing LISTING = new Listing(new ListingId("SYN.XETR"), "SYN", "XETR", "Xetra", "EUR", BigDecimal.ONE);

    @Test void switchesAndActivityChangesUpdateTheMarkers() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        CountDownLatch subscribed = new CountDownLatch(1);
        CountDownLatch resubscribed = new CountDownLatch(2);
        List<Consumer<HistoricalDataSnapshot>> callbacks = new CopyOnWriteArrayList<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }
            @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                callbacks.add(onSnapshot);
                subscribed.countDown();
                resubscribed.countDown();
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
        SimpleObjectProperty<TradeActivity> activity = new SimpleObjectProperty<>(TradeActivity.EMPTY);
        HistoricalChartView[] view = new HistoricalChartView[1];
        ConnectionController[] connection = new ConnectionController[1];
        Stage[] stage = new Stage[1];
        TradeLayers previous = ChartPreferences.tradeLayers();
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new HistoricalChartView(overview, connection[0]);
                view[0].setTradeLayers(TradeLayers.ALL);
                view[0].setTradeActivity(activity);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 900, 600));
                stage[0].show();
                view[0].openEntry(new WatchlistEntry("Synthetik", LISTING));
                return null;
            });
            assertTrue(subscribed.await(60, TimeUnit.SECONDS));
            onFx(() -> { callbacks.get(0).accept(new HistoricalDataSnapshot(LISTING, AggregationPeriod.FIVE_MINUTES,
                    candles(), null, null)); return null; });
            CandleChart chart = onFx(() -> (CandleChart) view[0].lookup("#chart-plot"));
            assertTrue(onFx(chart::tradeMarkers).isEmpty(), "empty depot and no orders draw nothing");

            TradeActivity.Order open = order(OrderLifecycleStatus.ACTIVE);
            onFx(() -> { activity.set(new TradeActivity(List.of(open), null,
                    List.of(new TradeActivity.Position("SYN", BigDecimal.TEN, new BigDecimal("100"), "EUR")))); return null; });
            assertEquals(List.of(TradeMarker.Kind.POSITION_ENTRY, TradeMarker.Kind.LIMIT_ORDER), kinds(chart));

            // The order is filled: its line disappears and the execution appears.
            onFx(() -> { activity.set(new TradeActivity(List.of(order(OrderLifecycleStatus.FILLED)),
                    List.of(new TradeActivity.Execution("1", "SYN", "XETR", "EUR", Side.BUY, BigDecimal.TEN,
                            new BigDecimal("99.5"), START.plusSeconds(610), ExecutionBookingStatus.BOOKED)),
                    activity.get().positions())); return null; });
            assertEquals(List.of(TradeMarker.Kind.POSITION_ENTRY, TradeMarker.Kind.EXECUTION), kinds(chart));
            assertEquals(2, onFx(() -> chart.tradeMarkers().get(1).candleIndex()));

            List<MenuItem> menu = onFx(view[0]::optionsMenu);
            CheckMenuItem orders = item(menu, "chart-trade-orders");
            CheckMenuItem positions = item(menu, "chart-trade-positions");
            CheckMenuItem executions = item(menu, "chart-trade-executions");
            assertTrue(orders.isSelected() && positions.isSelected() && executions.isSelected());
            onFx(() -> { positions.setSelected(false); return null; });
            assertEquals(List.of(TradeMarker.Kind.EXECUTION), kinds(chart));
            onFx(() -> { executions.setSelected(false); return null; });
            assertTrue(onFx(chart::tradeMarkers).isEmpty());
            assertEquals(new TradeLayers(true, false, false), ChartPreferences.tradeLayers());
            onFx(() -> { view[0].setTradeLayers(TradeLayers.ALL); return null; });
            assertTrue(onFx(positions::isSelected), "menu follows the switches");
            // Style, range and interval open to the side: one below the other they were higher than a small screen.
            assertTrue(menu.size() <= 14, () -> menu.size() + " entries");
            assertEquals(List.of("Darstellung", "Zeitraum", "Intervall", "Trend in Worten"), menu.stream().filter(javafx.scene.control.Menu.class::isInstance).map(MenuItem::getText).toList());

            // Another listing of the instrument at another venue shows the position only.
            Listing other = new Listing(new ListingId("SYN.TGAT"), "SYN", "TGAT", "Tradegate", "EUR", BigDecimal.ONE);
            onFx(() -> { view[0].openEntry(new WatchlistEntry("Synthetik", other)); return null; });
            assertTrue(onFx(chart::tradeMarkers).isEmpty(), "no markers until the new candles arrive");
            assertTrue(resubscribed.await(60, TimeUnit.SECONDS), "history for the new venue requested");
            onFx(() -> { callbacks.get(callbacks.size() - 1).accept(new HistoricalDataSnapshot(other,
                    AggregationPeriod.FIVE_MINUTES, candles(), null, null)); return null; });
            assertEquals(List.of(TradeMarker.Kind.POSITION_ENTRY), kinds(chart));
            onFx(() -> { view[0].close(); stage[0].close(); connection[0].close(); return null; });
        } finally {
            ChartPreferences.setTradeLayers(previous);
            Platform.exit();
        }
    }

    private static TradeActivity.Order order(OrderLifecycleStatus status) {
        return new TradeActivity.Order("1", "SYN", "XETR", "EUR", Side.BUY, Type.LIMIT, BigDecimal.TEN,
                new BigDecimal("99.5"), null, status);
    }

    private static List<TradeMarker.Kind> kinds(CandleChart chart) throws Exception {
        return onFx(() -> chart.tradeMarkers().stream().map(TradeMarker::kind).toList());
    }

    private static CheckMenuItem item(List<MenuItem> menu, String id) {
        return (CheckMenuItem) menu.stream().filter(item -> id.equals(item.getId())).findFirst().orElseThrow();
    }

    private static List<Candle> candles() {
        List<Candle> result = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            BigDecimal open = BigDecimal.valueOf(100 + (i % 4) * 0.25);
            result.add(new Candle(START.plusSeconds(i * 300L), open, open.add(BigDecimal.ONE),
                    open.subtract(BigDecimal.ONE), open.add(new BigDecimal("0.1")), 500));
        }
        return result;
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
