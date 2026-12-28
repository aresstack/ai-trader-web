package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.contribution.ContributionMatrix;
import com.aresstack.aitrader.analysis.contribution.IndexContributionCalculator;
import com.aresstack.aitrader.analysis.contribution.IndexContributions;
import com.aresstack.aitrader.analysis.contribution.IndexSeries;
import com.aresstack.aitrader.analysis.contribution.IndexWeights;
import com.aresstack.aitrader.analysis.contribution.MemberSeries;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.SplitPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Moving the mouse over a full trading day at one minute must never repaint the candles or the
 * matrix of the index members: only the layer with the crosshair follows, once per frame however
 * many movements arrive. The timings are printed for comparison, not asserted.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CrosshairResponsivenessTest {
    private static final int CANDLES = 840;
    private static final int MEMBERS = 40;

    @Test void measuresMouseMovement() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        List<Candle> candles = candles();
        for (boolean withMembers : new boolean[] {false, true}) {
            IndexContributionPane[] members = new IndexContributionPane[1];
            CandleChart chart = onFx(() -> {
                CandleChart created = new CandleChart();
                created.setDark(true);
                created.setPeriod(AggregationPeriod.ONE_MINUTE);
                created.setCaption("DAX");
                created.setCandles(candles);
                Stage stage = new Stage();
                if (withMembers) {
                    IndexContributionPane pane = new IndexContributionPane();
                    members[0] = pane;
                    pane.applyOptions("points,interval,NET,all,matrix,std");
                    pane.setIndexName("DAX", false);
                    created.setLeftInset(190);
                    created.setOnTimeView(pane::setTimeView);
                    pane.setOnHover(created::setLinkedIndex);
                    pane.setResult(new IndexContributions.Result(matrix(candles), List.of(), Instant.now()));
                    SplitPane split = new SplitPane(created, pane);
                    split.setOrientation(Orientation.VERTICAL);
                    stage.setScene(new Scene(split, 1800, 1300));
                } else {
                    stage.setScene(new Scene(created, 1800, 650));
                }
                stage.show();
                return created;
            });
            Thread.sleep(1500);
            Node canvas = onFx(() -> chart.getChildrenUnmodifiable().get(0));
            // Warm-up, then: FX thread time per event, and time per frame when eight events arrive per frame.
            perEvent(canvas, 300);
            perFrame(canvas, 5, 1);
            long[] chartBefore = onFx(chart::paintPasses);
            long[] paneBefore = withMembers ? onFx(members[0]::paintPasses) : null;
            double event = perEvent(canvas, 600);
            double idle = perFrame(canvas, 60, 0);
            double single = perFrame(canvas, 60, 1);
            double frame = perFrame(canvas, 60, 8);
            long[] chartAfter = onFx(chart::paintPasses);
            assertEquals(chartBefore[0], chartAfter[0], "moving the mouse must not repaint the candles");
            long frames = 181;
            long moves = 600 + 60 + 480;
            assertTrue(chartAfter[1] - chartBefore[1] <= frames + 2,
                    moves + " movements in " + frames + " frames painted the crosshair " + (chartAfter[1] - chartBefore[1]) + " times");
            assertTrue(chartAfter[1] > chartBefore[1], "the crosshair follows the mouse");
            if (withMembers) {
                long[] paneAfter = onFx(members[0]::paintPasses);
                assertEquals(paneBefore[0], paneAfter[0], "the chart's crosshair must not repaint the matrix of the members");
                assertTrue(paneAfter[1] > paneBefore[1], "the members show the chart's crosshair");
            }
            onFx(() -> {
                move(canvas, 900, 220);
                demo.ui.fx.UiPreview.write(chart.getScene().getRoot(), withMembers ? "crosshair-with-members.png" : "crosshair-chart-only.png");
                return null;
            });
            System.out.printf("CROSSHAIR %s: %.2f ms per mouse event; per frame: %.1f ms idle, %.1f ms at 1 event, %.1f ms at 8 events%n",
                    withMembers ? "with 40 members" : "chart only", event, idle, single, frame);
        }
    }

    private static double perEvent(Node canvas, int count) throws Exception {
        return onFx(() -> {
            long start = System.nanoTime();
            for (int i = 0; i < count; i++) move(canvas, 300 + i % 1200, 100 + i % 300);
            return (System.nanoTime() - start) / 1e6 / count;
        });
    }

    private static double perFrame(Node canvas, int frames, int eventsPerFrame) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        long[] span = new long[2];
        Platform.runLater(() -> new AnimationTimer() {
            int frame = -1;

            @Override public void handle(long now) {
                if (frame < 0) span[0] = System.nanoTime();
                if (++frame >= frames) {
                    span[1] = System.nanoTime();
                    stop();
                    done.countDown();
                    return;
                }
                for (int i = 0; i < eventsPerFrame; i++) move(canvas, 300 + (frame * eventsPerFrame + i) * 2 % 1200, 100 + frame * 3 % 300);
            }
        }.start());
        if (!done.await(120, TimeUnit.SECONDS)) throw new AssertionError("frames did not finish");
        return (span[1] - span[0]) / 1e6 / frames;
    }

    private static void move(Node canvas, double x, double y) {
        Point2D scene = canvas.localToScene(x, y);
        Event.fireEvent(canvas, new MouseEvent(MouseEvent.MOUSE_MOVED, scene.getX(), scene.getY(), scene.getX(), scene.getY(),
                MouseButton.NONE, 0, false, false, false, false, false, false, false, true, false, false, null));
    }

    private static List<Candle> candles() {
        Random random = new Random(7);
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-12-28T07:00:00Z");
        double price = 24_000;
        for (int i = 0; i < CANDLES; i++) {
            double open = price;
            price += random.nextGaussian() * 6;
            double high = Math.max(open, price) + random.nextDouble() * 4;
            double low = Math.min(open, price) - random.nextDouble() * 4;
            candles.add(new Candle(start.plusSeconds(60L * i), decimal(open), decimal(high), decimal(low), decimal(price), 1000 + random.nextInt(5000)));
        }
        return candles;
    }

    private static ContributionMatrix matrix(List<Candle> candles) {
        Random random = new Random(11);
        Instant[] times = candles.stream().map(Candle::time).toArray(Instant[]::new);
        double[] closes = candles.stream().mapToDouble(candle -> candle.close().doubleValue()).toArray();
        List<MemberSeries> members = new ArrayList<>();
        Map<String, Double> caps = new LinkedHashMap<>();
        for (int member = 0; member < MEMBERS; member++) {
            double[] series = new double[candles.size()];
            double price = 40 + member * 7;
            for (int i = 0; i < series.length; i++) {
                price *= 1 + random.nextGaussian() * 0.0006;
                series[i] = price;
            }
            members.add(new MemberSeries("M" + member, "Mitglied " + member + " AG", series));
            caps.put("M" + member, 5e9 + member * 3e9);
        }
        return IndexContributionCalculator.compute(new IndexSeries(times, closes, Duration.ofMinutes(1)), members,
                IndexWeights.byCapitalisation(caps, IndexWeights.Quality.ESTIMATED, "Test", Instant.now()));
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
