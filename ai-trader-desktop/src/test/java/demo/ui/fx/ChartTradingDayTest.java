package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
import java.util.Optional;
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
    /** Traded at any hour of any day, so there is always a running day; it begins at midnight UTC. */
    private static final Instrument COIN = new Instrument("DEMOCOIN", "Demo Coin (USD)", "", "USD", "", "DEMO09",
            BigDecimal.ONE, List.of("BTS"), "", "Kryptowährung");
    private static final Listing COINS = new Listing(new ListingId("DEMOCOIN.BTS"), "DEMOCOIN", "BTS", "Bitstamp Currencies", "USD", BigDecimal.ONE);
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("ccc dd.MM.", Locale.GERMAN);

    @BeforeAll static void toolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void done() {
        Platform.exit();
    }

    /** Prices of one listing: candles that are asked for or pushed, and the trades of the running stream. */
    private static final class Market implements HistoricalDataPort, MarketDataPort {
        private final List<Candle> candles = new CopyOnWriteArrayList<>();
        private final List<Candle> days = new CopyOnWriteArrayList<>();
        private final List<HistoryRequest> asked = new CopyOnWriteArrayList<>();
        private volatile Runnable push = () -> { };
        private volatile java.util.function.Consumer<MarketDataSnapshot> trades = snapshot -> { };
        private volatile MarketDataSnapshot quote;

        @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
            Instant start = request.startInstant(ZoneId.systemDefault());
            List<Candle> source = request.period() == AggregationPeriod.ONE_DAY ? days : candles;
            return new HistoricalDataSnapshot(listing, request.period(), source.stream().filter(candle -> !candle.time().isBefore(start)).toList(), null, null);
        }

        @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                java.util.function.Consumer<HistoricalDataSnapshot> onSnapshot, java.util.function.Consumer<Throwable> onError) {
            asked.add(request);
            push = () -> onSnapshot.accept(load(listing, request));
            push.run();
            return () -> { };
        }

        @Override public MarketDataSnapshot load(Listing listing) {
            return quote;
        }

        @Override public Subscription subscribe(Listing listing, java.util.function.Consumer<MarketDataSnapshot> onSnapshot,
                java.util.function.Consumer<Throwable> onError) {
            trades = onSnapshot;
            if (quote != null) onSnapshot.accept(quote);
            return () -> { };
        }

        void trade(Listing listing, String price, Instant time, String previousClose) {
            quote = new MarketDataSnapshot(listing, "test", Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.ONE, time)),
                    Optional.empty(), Optional.empty(), Optional.of(new BigDecimal(previousClose)), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Instant.now());
            trades.accept(quote);
        }
    }

    /** One chart in a window of its own, connected to a market. */
    private record Desk(HistoricalChartView view, CandleChart chart, Stage stage) {
        static Desk open(Market market, Instrument instrument, Listing listing, ChartRange range, AggregationPeriod period) throws Exception {
            MarketOverview overview = new MarketOverview(query -> List.of(instrument), any -> List.of(listing), market, market, List::of);
            Desk desk = onFx(() -> {
                ConnectionController connection = new ConnectionController(connected());
                connection.connect();
                HistoricalChartView view = new HistoricalChartView(overview, connection);
                view.applySettings(new PanelSettings.ChartSettings(range, period, ChartStyle.CANDLESTICK, true, List.of(), List.of()));
                Stage stage = new Stage();
                stage.setScene(new Scene(view, 1100, 700));
                stage.show();
                connection.stateProperty().addListener((state, before, now) -> {
                    if (now == ConnectionController.State.CONNECTED) view.showSelection(instrument, listing);
                });
                if (connection.state() == ConnectionController.State.CONNECTED) view.showSelection(instrument, listing);
                return new Desk(view, (CandleChart) view.lookup("#chart-plot"), stage);
            });
            await(() -> onFx(() -> !desk.chart().candles().isEmpty()), "candles");
            return desk;
        }

        String text(String id) throws Exception {
            return onFx(() -> ((Label) view.lookup(id)).getText());
        }

        int candles() throws Exception {
            return onFx(() -> chart.candles().size());
        }

        void close() throws Exception {
            onFx(() -> {
                view.close();
                stage.close();
                return null;
            });
        }
    }

    private static Candle candle(Instant time, String price) {
        BigDecimal value = new BigDecimal(price);
        return new Candle(time, value, value, value, value, 1L);
    }

    @Test void theOldDayStaysUntilTheNewOneHasAPrice() throws Exception {
        LocalDate today = LocalDate.now(UTC);
        LocalDate yesterday = today.minusDays(1);
        Instant begin = yesterday.atStartOfDay(UTC).toInstant();
        Market market = new Market();
        for (int minute = 0; minute < 1440; minute++) market.candles.add(candle(begin.plusSeconds(60L * minute), "103"));
        for (int day = 5; day > 0; day--) {
            market.days.add(candle(today.minusDays(day).atStartOfDay(ZoneId.systemDefault()).toInstant(), day == 1 ? "103" : day == 2 ? "100" : "90"));
        }
        // The stream has already gone over to the next day: what it calls the previous close is yesterday's own.
        market.quote = null;
        Desk desk = Desk.open(market, COIN, COINS, ChartRange.TODAY, AggregationPeriod.ONE_MINUTE);
        try {
            market.trade(COINS, "103", begin.plusSeconds(1439 * 60L + 30), "103");
            assertEquals(1440, desk.candles());
            assertEquals(1440, (int) onFx(desk.chart()::visibleSlots), "yesterday as a whole");
            assertEquals(WEEKDAY.format(yesterday), desk.text("#chart-day"));
            await(() -> desk.text("#chart-change").equals("3,00 %"), "yesterday's own change, not nothing");

            // The first price of today: yesterday is gone, and today is written from its beginning.
            Instant morning = today.atStartOfDay(UTC).toInstant();
            market.trade(COINS, "104", morning, "103");
            await(() -> desk.candles() == 1, "only today");
            assertEquals(WEEKDAY.format(today), desk.text("#chart-day"));
            await(() -> desk.text("#chart-change").equals("0,97 %"), "against yesterday's close");
            // The provider's next list still ends with yesterday; the new day stays.
            market.push.run();
            onFx(() -> null);
            assertEquals(List.of(morning), onFx(() -> desk.chart().candles().stream().map(Candle::time).toList()));
            for (int minute = 1; minute < 30; minute++) market.trade(COINS, "104", morning.plusSeconds(60L * minute), "103");
            await(() -> desk.candles() == 30, "half an hour");
            assertEquals(0, (int) onFx(desk.chart()::firstVisible), "from the beginning of the day");
            assertEquals(30, (int) onFx(desk.chart()::visibleSlots));
            for (int minute = 30; minute < 130; minute++) market.trade(COINS, "104", morning.plusSeconds(60L * minute), "103");
            await(() -> desk.candles() == 130, "two hours");
            assertEquals(100, (int) onFx(desk.chart()::visibleSlots), "a running day is followed by its latest candles");
            assertEquals(30, (int) onFx(desk.chart()::firstVisible));
        } finally {
            desk.close();
        }
    }

    @Test void fiveDaysAreTheLastFiveTradingDays() throws Exception {
        VenueHours hours = VenueHours.of(SHARE, NEW_YORK);
        LocalDate last = hours.dayAt(Instant.now()), next = hours.before(last);
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = hours.before(next); days.size() < 7; day = hours.before(day)) days.addFirst(day);
        Market market = new Market();
        for (LocalDate day : days) market.candles.addAll(quarters(day, 26));
        Desk desk = Desk.open(market, SHARE, NEW_YORK, ChartRange.FIVE_DAYS, AggregationPeriod.FIFTEEN_MINUTES);
        try {
            assertEquals(5 * 26, desk.candles(), "nobody has traded since: the last five days with prices");
            assertEquals(days.get(2), LocalDate.ofInstant(onFx(() -> desk.chart().candles().getFirst().time()), ZONE));
            assertEquals(5 * 26, (int) onFx(desk.chart()::visibleSlots), "the range is seen as a whole");
            assertEquals("", desk.text("#chart-day"), "a longer range has no single day");

            market.candles.addAll(quarters(next, 1));
            market.push.run();
            await(() -> desk.candles() == 4 * 26 + 1, "the first price of the next day takes the first of the five away");
            assertEquals(days.get(3), LocalDate.ofInstant(onFx(() -> desk.chart().candles().getFirst().time()), ZONE));
            assertEquals(4 * 26 + 1, (int) onFx(desk.chart()::visibleSlots), "still seen as a whole");
            market.candles.addAll(quarters(next, 26).subList(1, 26));
            market.push.run();
            await(() -> desk.candles() == 5 * 26, "that day runs on");

            // Who looks at a part of the range keeps those candles in view when another day drops off.
            onFx(() -> {
                for (int i = 0; i < 6; i++) desk.chart().zoomTime(true, desk.chart().getWidth() / 2);
                return null;
            });
            int first = onFx(desk.chart()::firstVisible), slots = onFx(desk.chart()::visibleSlots);
            assertTrue(first > 26 && first + slots < 5 * 26, first + " to " + (first + slots));
            Instant begun = onFx(() -> desk.chart().candles().get(first).time());
            market.candles.addAll(quarters(last, 1));
            market.push.run();
            await(() -> desk.candles() == 4 * 26 + 1, "the next day");
            assertEquals(begun, onFx(() -> desk.chart().candles().get(desk.chart().firstVisible()).time()));
            assertEquals(slots, (int) onFx(desk.chart()::visibleSlots));
        } finally {
            desk.close();
        }
    }

    private static List<Candle> quarters(LocalDate day, int count) {
        Instant open = day.atTime(9, 30).atZone(ZONE).toInstant();
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < count; i++) candles.add(candle(open.plusSeconds(900L * i), "50"));
        return candles;
    }

    @Test void showsTheLastDayWithPricesAsAWholeAndNamesIt() throws Exception {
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
            String expected = WEEKDAY.format(day);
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

            // The status line names the day of the last candle, because it is not today.
            String status = onFx(() -> ((Label) view[0].lookup("#chart-status")).getText());
            assertTrue(status.contains("Letzte Kerze " + DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(
                    last.time().plusSeconds(60).atZone(ZoneId.systemDefault()))), status);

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
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < end) {
            if (check.holds()) return;
            Thread.sleep(20);
        }
        throw new AssertionError("not reached: " + what);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
