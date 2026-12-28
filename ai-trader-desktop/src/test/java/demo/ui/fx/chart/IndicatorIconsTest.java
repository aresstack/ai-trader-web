package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Every indicator has its drawn symbol for the chart's legend, in the format the reader understands. */
class IndicatorIconsTest {
    @Test void everyIndicatorHasAReadableIcon() {
        for (IndicatorType type : IndicatorType.values()) {
            assertTrue(IndicatorIcons.of(type).isPresent(), "indicators/" + type.id() + ".svg");
            assertFalse(IndicatorIcons.of(type).orElseThrow().parts().isEmpty());
        }
    }
}
