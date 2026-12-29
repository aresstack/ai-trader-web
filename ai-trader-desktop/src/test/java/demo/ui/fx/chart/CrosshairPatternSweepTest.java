package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real mouse pointer sweeps over a chart full of patterns: the crosshair has to arrive at every candle. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CrosshairPatternSweepTest {
    @Test void crosshairReachesEveryCandleUnderTheMouse() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        List<Candle> candles = candles(400);
        List<PatternMatch> matches = PatternRegistry.standard().detect(PatternSeries.of(candles), EnumSet.allOf(PatternKind.class));
        int[] hovered = {-1};
        CandleChart chart = onFx(() -> {
            CandleChart created = new CandleChart();
            created.setDark(true);
            created.setPeriod(AggregationPeriod.ONE_MINUTE);
            created.setCandles(candles);
            created.setPatterns(matches);
            created.setOnTimeView(view -> hovered[0] = view.hovered());
            Stage stage = new Stage();
            stage.setScene(new Scene(created, 1500, 800));
            stage.setX(50);
            stage.setY(50);
            stage.show();
            return created;
        });
        Thread.sleep(1500);
        Node canvas = onFx(() -> chart.getChildrenUnmodifiable().get(0));
        Robot robot = onFx(Robot::new);
        System.out.println("SWEEP " + matches.size() + " patterns, " + onFx(() -> chart.patternLayer().roundMarkers().size()) + " round markers");
        int misses = 0;
        int unpainted = 0;
        long worst = 0;
        long sceneBefore = onFx(chart::paintPasses)[0];
        int steps = 0;
        for (double y : new double[] {150, 300, 450}) {
            for (double x = 60; x < 1400; x += 3) {
                double px = x, py = y;
                long[] before = onFx(chart::paintPasses);
                int was = hovered[0];
                long start = System.nanoTime();
                onFx(() -> {
                    Point2D screen = canvas.localToScreen(px, py);
                    robot.mouseMove(screen);
                    return null;
                });
                Thread.sleep(40);
                onFx(() -> null);
                worst = Math.max(worst, (System.nanoTime() - start) / 1_000_000 - 40);
                int expected = onFx(() -> chart.candleIndexAt(px));
                // The pointer lands on whole screen pixels: at the edge of a candle its neighbour is as right.
                int near = onFx(() -> chart.candleIndexAt(px - 1));
                long[] after = onFx(chart::paintPasses);
                steps++;
                if (hovered[0] != expected && hovered[0] != near) {
                    misses++;
                    if (misses <= 10) System.out.println("SWEEP miss at " + px + "," + py + ": crosshair at " + hovered[0] + ", mouse over " + expected);
                }
                if (hovered[0] != was && after[1] == before[1]) {
                    unpainted++;
                    if (unpainted <= 10) System.out.println("SWEEP not painted at " + px + "," + py);
                }
            }
        }
        long scenes = onFx(chart::paintPasses)[0] - sceneBefore;
        System.out.println("SWEEP " + steps + " steps, " + misses + " misses, " + unpainted + " unpainted, " + scenes + " picture repaints, worst step " + worst + " ms");
        assertEquals(0, misses, "the crosshair did not follow the mouse everywhere");
        assertEquals(0, scenes, "pointing at patterns repainted the candles");
        assertTrue(onFx(chart::paintPasses)[2] > 3, "the patterns answer the mouse on their own layer");
        assertEquals(0, unpainted, "the crosshair moved without being painted");
    }

    /** The same sweep in the real chart window of the demo market, with its header, footer and read-out around the plot. */
    @Test void crosshairFollowsInTheChartWindow() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        java.time.Clock clock = java.time.Clock.fixed(Instant.parse("2026-03-04T15:20:00Z"), java.time.ZoneId.of("Europe/Berlin"));
        var broker = com.aresstack.aitrader.adapter.demo.app.DemoBroker.create(
                com.aresstack.aitrader.application.trading.desk.TradingEnvironment.forTest(com.aresstack.aitrader.domain.trading.TradingMode.DEMO, clock));
        broker.connect();
        var overview = new com.aresstack.aitrader.application.MarketOverview(broker.instrumentSearchPort(), broker.listingPort(),
                broker.historicalDataPort(), broker.marketDataPort(), List::of);
        demo.ui.fx.HistoricalChartView view = onFx(() -> {
            var connection = new demo.ui.fx.connection.ConnectionController(broker);
            connection.connect();
            var created = new demo.ui.fx.HistoricalChartView(overview, connection);
            Stage stage = new Stage();
            Scene scene = new Scene(created, 1500, 900);
            demo.ui.fx.Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.setX(50);
            stage.setY(50);
            stage.show();
            return created;
        });
        var share = overview.findInstruments("Demo Bank").instruments().getFirst();
        onFx(() -> {
            view.showSelection(share, overview.listings(share).getFirst());
            return null;
        });
        for (int i = 0; i < 100 && onFx(() -> view.chart().projection() == null); i++) Thread.sleep(100);
        onFx(() -> {
            view.applySettings(new com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings(
                    com.aresstack.aitrader.domain.ChartRange.FIVE_DAYS, AggregationPeriod.FIFTEEN_MINUTES,
                    com.aresstack.aitrader.domain.ChartStyle.CANDLESTICK, true, List.of(), List.of()));
            view.setPatterns(EnumSet.allOf(PatternKind.class));
            return null;
        });
        Thread.sleep(3000);
        CandleChart chart = view.chart();
        Node canvas = onFx(() -> chart.getChildrenUnmodifiable().get(0));
        Robot robot = onFx(Robot::new);
        System.out.println("WINDOW " + onFx(() -> chart.patterns().size()) + " patterns, canvas " + onFx(() -> canvas.getBoundsInLocal()));
        int late = 0;
        int steps = 0;
        long sceneBefore = onFx(chart::paintPasses)[0];
        List<double[]> spots = new ArrayList<>();
        for (double y : new double[] {120, 260, 400}) {
            for (double x = 40; x < 1380; x += 3) spots.add(new double[] {x, y});
        }
        // And across every candlestick marker, where the mouse is on a symbol.
        for (double[] marker : onFx(() -> chart.patternLayer().roundMarkers())) {
            for (double dx = -12; dx <= 12; dx += 2) spots.add(new double[] {marker[0] + dx, marker[1]});
        }
        {
            for (double[] spot : spots) {
                double px = spot[0], py = spot[1];
                onFx(() -> {
                    robot.mouseMove(canvas.localToScreen(px, py));
                    return null;
                });
                Thread.sleep(60);
                steps++;
                // Whatever the mouse changed has to be on screen by now: nothing may wait for the next movement.
                boolean waiting = onFx(chart::paintWaiting);
                if (waiting) {
                    late++;
                    if (late <= 10) System.out.println("WINDOW still unpainted 60 ms after the mouse stopped at " + px + "," + py);
                }
            }
        }
        System.out.println("WINDOW " + steps + " steps, " + late + " left unpainted, " + (onFx(chart::paintPasses)[0] - sceneBefore) + " picture repaints");
        assertEquals(0, late, "the crosshair waited for the next mouse movement");
        assertEquals(sceneBefore, onFx(chart::paintPasses)[0], "pointing at patterns repainted the candles");
    }

    static List<Candle> candles(int count) {
        Random random = new Random(21);
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-12-28T07:00:00Z");
        double price = 24_000;
        double drift = 0;
        for (int i = 0; i < count; i++) {
            if (i % 25 == 0) drift = random.nextGaussian() * 2.5;
            double open = price;
            price += drift + random.nextGaussian() * 6;
            double high = Math.max(open, price) + random.nextDouble() * 5;
            double low = Math.min(open, price) - random.nextDouble() * 5;
            candles.add(new Candle(start.plusSeconds(60L * i), decimal(open), decimal(high), decimal(low), decimal(price), 1000 + random.nextInt(5000)));
        }
        return candles;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(Math.round(value * 100) / 100.0);
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(120, TimeUnit.SECONDS);
    }
}
