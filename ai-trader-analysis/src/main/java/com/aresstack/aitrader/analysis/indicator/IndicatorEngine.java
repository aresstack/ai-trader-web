package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.domain.Candle;

import java.util.ArrayList;
import java.util.List;

/**
 * Computes indicators from real candles. Implementations wrap a library; callers, including
 * the chart, the assistant and a screener, only see the application's own types.
 */
public interface IndicatorEngine {
    IndicatorResult compute(IndicatorSpec spec, List<Candle> candles);

    default List<IndicatorResult> computeAll(List<IndicatorSpec> specs, List<Candle> candles) {
        List<IndicatorResult> results = new ArrayList<>(specs.size());
        for (IndicatorSpec spec : specs) results.add(compute(spec, candles));
        return results;
    }
}
