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
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A chart that nobody sees paints nothing, however many prices arrive, and is up to date when it is seen again: in a tab that is
 * not chosen it is hidden, and with its perspective in the background it is not in the window at all.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HiddenChartTest {
    @Test void paintsNothingWhileItIsHidden() throws Exception {
        paintsOnlyWhileItCanBeSeen((place, around) -> place.setVisible(false), (place, around) -> place.setVisible(true));
    }

    @Test void paintsNothingWhileItIsOutOfTheWindow() throws Exception {
        paintsOnlyWhileItCanBeSeen((place, around) -> around.getChildren().remove(place), (place, around) -> around.getChildren().add(place));
    }

    private static void paintsOnlyWhileItCanBeSeen(BiConsumer<StackPane, StackPane> away, BiConsumer<StackPane, StackPane> back) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        StackPane place = onFx(StackPane::new), around = onFx(StackPane::new);
        CandleChart chart = onFx(() -> {
            CandleChart created = new CandleChart();
            created.setPeriod(AggregationPeriod.ONE_MINUTE);
            created.setCandles(candles(200));
            place.getChildren().add(created);
            around.getChildren().add(place);
            Stage stage = new Stage();
            stage.setScene(new Scene(around, 900, 500));
            stage.show();
            return created;
        });
        await(() -> chart.paintPasses()[0] > 0 && !chart.paintWaiting());

        long before = onFx(() -> {
            away.accept(place, around);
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
        assertEquals(before, onFx(() -> chart.paintPasses()[0]), "nothing is painted while nobody looks");
        assertTrue(onFx(chart::paintWaiting), "but it knows that its picture is old");

        onFx(() -> {
            back.accept(place, around);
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
