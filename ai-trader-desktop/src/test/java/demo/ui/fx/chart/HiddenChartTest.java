package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chart in a perspective in the background paints nothing, however many prices arrive, and is up to date when it is seen again. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HiddenChartTest {
    @Test void paintsOnlyWhileItCanBeSeen() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        StackPane perspective = onFx(StackPane::new);
        CandleChart chart = onFx(() -> {
            CandleChart created = new CandleChart();
            created.setPeriod(AggregationPeriod.ONE_MINUTE);
            created.setCandles(candles(200));
            perspective.getChildren().add(created);
            Stage stage = new Stage();
            stage.setScene(new Scene(new StackPane(perspective), 900, 500));
            stage.show();
            return created;
        });
        await(() -> chart.paintPasses()[0] > 0 && !chart.paintWaiting());

        long before = onFx(() -> {
            perspective.setVisible(false);
            return chart.paintPasses()[0];
        });
        for (int update = 1; update <= 5; update++) {
            int count = 200 + update;
            onFx(() -> {
                chart.setCandles(candles(count));
                return null;
            });
            Thread.sleep(60);
        }
        assertEquals(before, onFx(() -> chart.paintPasses()[0]), "nothing is painted in the background");
        assertTrue(onFx(chart::paintWaiting), "but it knows that its picture is old");

        onFx(() -> {
            perspective.setVisible(true);
            return null;
        });
        await(() -> !chart.paintWaiting());
        assertEquals(before + 1, onFx(() -> chart.paintPasses()[0]), "five updates cost one picture");
        onFx(() -> {
            chart.setCandles(candles(210));
            return null;
        });
        await(() -> chart.paintPasses()[0] == before + 2);
        assertFalse(onFx(chart::paintWaiting));
    }

    private static List<Candle> candles(int count) {
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-07-01T07:00:00Z");
        for (int i = 0; i < count; i++) {
            BigDecimal price = BigDecimal.valueOf(100 + i % 7);
            candles.add(new Candle(start.plusSeconds(60L * i), price, price.add(BigDecimal.ONE), price.subtract(BigDecimal.ONE), price, BigDecimal.TEN));
        }
        return candles;
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!onFx(condition)) {
            assertTrue(System.nanoTime() < end, "not reached within 20 seconds");
            Thread.sleep(20);
        }
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
