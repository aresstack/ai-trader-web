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

    /**
     * As {@link #compute(IndicatorSpec, List)} with what lies outside the candle list, e.g. the
     * daily candles before an intraday chart. Engines that know no such indicator ignore it.
     */
    default IndicatorResult compute(IndicatorSpec spec, List<Candle> candles, IndicatorContext context) {
        return compute(spec, candles);
    }

    default List<IndicatorResult> computeAll(List<IndicatorSpec> specs, List<Candle> candles, IndicatorContext context) {
        List<IndicatorResult> results = new ArrayList<>(specs.size());
        for (IndicatorSpec spec : specs) results.add(compute(spec, candles, context));
        return results;
    }

    default List<IndicatorResult> computeAll(List<IndicatorSpec> specs, List<Candle> candles) {
        List<IndicatorResult> results = new ArrayList<>(specs.size());
        for (IndicatorSpec spec : specs) results.add(compute(spec, candles));
        return results;
    }
}
