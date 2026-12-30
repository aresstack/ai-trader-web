package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The chart knows where it has painted the names of the compared securities, so that a problem report can cover them. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ComparisonNamesTest {
    @Test void everyNameInThePictureIsTold() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        onFx(() -> {
            CandleChart chart = new CandleChart();
            chart.setPeriod(AggregationPeriod.ONE_MINUTE);
            chart.setCandles(candles(100, 0.05));
            Stage stage = new Stage();
            stage.setScene(new Scene(chart, 900, 480));
            stage.show();
            try {
                chart.layout();
                assertEquals(List.of(), chart.namesPainted());
                chart.setComparisons(new ComparisonLayer.Group("Demo Industrie", 100, LocalDate.of(2026, 3, 1), List.of(
                        new ComparisonLayer.Line("bank", "Demo Bank", "", candles(50, 0.01), AggregationPeriod.ONE_MINUTE, 50),
                        new ComparisonLayer.Line("pharma", "Demo Pharma", "", candles(80, -0.03), AggregationPeriod.ONE_MINUTE, 80))), true);
                chart.layout();
                UiPreview.write(chart, "comparison-names.png");
                List<Bounds> names = chart.namesPainted();
                // Three in the legend, and the two compared ones once more beside the axis.
                assertEquals(5, names.size(), names.toString());
                assertEquals(2, names.stream().filter(place -> place.getMinX() > 900 - CandleChart.RIGHT).count());
                for (Bounds one : names) {
                    assertTrue(one.getMinX() >= 0 && one.getMaxX() <= 900 && one.getMinY() >= 0 && one.getMaxY() <= 480, one.toString());
                    for (Bounds other : names) if (one != other) assertFalse(one.intersects(other), one + " " + other);
                }
                chart.setComparisons(ComparisonLayer.Group.NONE, false);
                chart.layout();
                assertEquals(List.of(), chart.namesPainted());
            } finally {
                stage.close();
            }
            return null;
        });
    }

    private static List<Candle> candles(double from, double step) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            BigDecimal price = BigDecimal.valueOf(from + i * step);
            candles.add(new Candle(Instant.parse("2026-03-02T09:00:00Z").plusSeconds(60L * i), price, price.add(BigDecimal.valueOf(0.1)), price, price, 100));
        }
        return candles;
    }
}
