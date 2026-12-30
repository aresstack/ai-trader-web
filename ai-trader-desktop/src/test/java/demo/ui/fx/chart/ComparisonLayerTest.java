package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Where compared securities stand in the picture, since when they are measured, and where their labels find room. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ComparisonLayerTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final AggregationPeriod MINUTE = AggregationPeriod.ONE_MINUTE;
    private static final List<Candle> CHART = minutes("2026-12-29T14:30:00Z", 101, 102, 104, 103);

    @Test void aWholeDayIsMeasuredFromTheCloseBeforeIt() {
        ComparisonLayer layer = layer(200, line("index", 200, minutes("2026-12-29T14:30:00Z", 202, 204, 206, 210)));
        double[] places = layer.prepare(CHART, MINUTE, 0, 4, BERLIN);
        assertEquals("seit 28.12.", layer.since());
        // The index gained up to five percent, so its line reaches the price the share would have with five percent.
        assertArrayEquals(new double[]{202, 210}, places, 1e-9);
        List<ComparisonLayer.Reading> readings = layer.readings(CHART, 3);
        assertEquals(List.of("Demo Industrie", "Demo-Index"), readings.stream().map(ComparisonLayer.Reading::label).toList());
        assertEquals(-48.5, readings.get(0).percent(), 1e-9);
        assertEquals(5, readings.get(1).percent(), 1e-9);
        assertEquals("+5,00 %", ComparisonLayer.percent(readings.get(1).percent()));
        assertEquals("–", ComparisonLayer.percent(Double.NaN));
    }

    @Test void aPartOfTheDayIsMeasuredFromItsOwnBeginning() {
        ComparisonLayer layer = layer(100, line("index", 200, minutes("2026-12-29T14:30:00Z", 202, 204, 206, 210)));
        layer.prepare(CHART, MINUTE, 1, 3, BERLIN);
        assertEquals("seit 15:31", layer.since(), "vom Schluss der Kerze links neben dem Bild");
        assertEquals(1.980, layer.readings(CHART, 3).get(0).percent(), 0.001);
        assertEquals(3.960, layer.readings(CHART, 3).get(1).percent(), 0.001);
    }

    @Test void withoutEveryCloseBeforeTheDayAllBeginAtTheSameCandle() {
        ComparisonLayer layer = layer(100, line("index", 200, minutes("2026-12-29T14:30:00Z", 202, 204, 206, 210)),
                line("other", Double.NaN, minutes("2026-12-29T14:31:00Z", 50, 51, 52)));
        layer.prepare(CHART, MINUTE, 0, 4, BERLIN);
        assertEquals("seit 15:31", layer.since());
        assertEquals(0, layer.readings(CHART, 0).get(0).percent(), 1e-9);
        assertEquals(0, layer.readings(CHART, 0).get(1).percent(), 1e-9);
        assertEquals(4, layer.readings(CHART, 3).get(2).percent(), 1e-9);
    }

    @Test void severalDaysNameTheDayAndDailyCandlesTheDate() {
        List<Candle> chart = new ArrayList<>(minutes("2026-12-28T14:30:00Z", 101, 102));
        chart.addAll(CHART);
        ComparisonLayer layer = layer(Double.NaN, line("index", Double.NaN, chart));
        layer.prepare(chart, MINUTE, 0, 6, BERLIN);
        assertEquals("seit 28.12. 15:31", layer.since());
        layer.prepare(chart, AggregationPeriod.ONE_DAY, 0, 6, BERLIN);
        assertEquals("seit 28.12.2026", layer.since());
        layer.set(ComparisonLayer.Group.NONE);
        assertEquals(0, layer.prepare(chart, MINUTE, 0, 6, BERLIN).length);
        assertEquals("", layer.since());
    }

    @Test void aLabelTakesTheNearestFreePlaceBesideTheAxis() {
        assertEquals(100, ComparisonLayer.free(100, 25, List.of(), 0, 300));
        assertEquals(12.5, ComparisonLayer.free(3, 25, List.of(), 0, 300), "nicht über den Rand hinaus");
        assertEquals(287.5, ComparisonLayer.free(400, 25, List.of(), 0, 300));
        List<double[]> price = List.of(new double[]{92, 108});
        assertEquals(121.5, ComparisonLayer.free(104, 25, price, 0, 300));
        assertEquals(78.5, ComparisonLayer.free(96, 25, price, 0, 300));
        // Between two labels there is only room for one that is lower than the gap.
        List<double[]> two = List.of(new double[]{60, 80}, new double[]{100, 120});
        assertEquals(133.5, ComparisonLayer.free(92, 25, two, 0, 300));
        assertEquals(90, ComparisonLayer.free(90, 15, two, 0, 300));
        assertEquals(50, ComparisonLayer.free(50, 25, List.of(new double[]{0, 300}), 0, 300), "wo nichts frei ist, bleibt der Platz");
    }

    private static ComparisonLayer layer(double before, ComparisonLayer.Line... lines) {
        ComparisonLayer layer = new ComparisonLayer();
        layer.set(new ComparisonLayer.Group("Demo Industrie", before, Double.isNaN(before) ? null : LocalDate.of(2026, 12, 28), List.of(lines)));
        return layer;
    }

    private static ComparisonLayer.Line line(String id, double before, List<Candle> candles) {
        return new ComparisonLayer.Line(id, id.equals("index") ? "Demo-Index" : "Demo Bank", "", candles, MINUTE, before);
    }

    private static List<Candle> minutes(String first, double... closes) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) {
            BigDecimal price = BigDecimal.valueOf(closes[i]);
            candles.add(new Candle(Instant.parse(first).plusSeconds(60L * i), price, price, price, price, 100));
        }
        return candles;
    }
}
