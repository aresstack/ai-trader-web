package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.evidence.Situation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MeasuringIndicatorsTest {
    @Test void theFastParabolicSarGivesTheValuesOfTheLibrary() {
        InventedMarket market = new InventedMarket(5, Situation.Market.US, 400, 0);
        Ta4jIndicatorEngine library = new Ta4jIndicatorEngine();
        MeasuringIndicators fast = new MeasuringIndicators(library);
        for (int share = 0; share < 6; share++) {
            List<Candle> candles = market.share(share).candles();
            for (IndicatorSpec spec : List.of(IndicatorSpec.of(IndicatorType.PARABOLIC_SAR),
                    new IndicatorSpec(IndicatorType.PARABOLIC_SAR, Map.of("step", 0.05, "maximum", 0.4)))) {
                IndicatorResult expected = library.compute(spec, candles);
                IndicatorResult actual = fast.compute(spec, candles);
                assertEquals(expected.warmUp(), actual.warmUp());
                double[] values = expected.line("value").orElseThrow().values();
                assertArrayEquals(values, actual.line("value").orElseThrow().values(), 1e-9 * values[values.length - 1]);
            }
        }
    }

    @Test void copesWithTheShortestHistories() {
        List<Candle> candles = new InventedMarket(5, Situation.Market.US, 3, 0).share(1).candles();
        MeasuringIndicators fast = new MeasuringIndicators(new Ta4jIndicatorEngine());
        IndicatorSpec spec = IndicatorSpec.of(IndicatorType.PARABOLIC_SAR);
        for (int size = 1; size <= 3; size++) {
            assertEquals(size, fast.compute(spec, candles.subList(0, size)).line("value").orElseThrow().values().length);
        }
    }
}
