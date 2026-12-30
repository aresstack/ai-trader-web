package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorContext;
import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.domain.Candle;

import java.util.List;

/**
 * The indicators as the chart computes them, fast enough for hundreds of ten-year histories. Only the
 * Parabolic SAR is computed here: the library starts from the first candle again for every value, which
 * takes a third of a second for one share. One pass gives the same values.
 */
final class MeasuringIndicators implements IndicatorEngine {
    private final IndicatorEngine engine;

    MeasuringIndicators(IndicatorEngine engine) {
        this.engine = engine;
    }

    @Override public IndicatorResult compute(IndicatorSpec spec, List<Candle> candles) {
        return compute(spec, candles, IndicatorContext.NONE);
    }

    @Override public IndicatorResult compute(IndicatorSpec spec, List<Candle> candles, IndicatorContext context) {
        if (spec.type() != IndicatorType.PARABOLIC_SAR || candles == null || candles.isEmpty()) return engine.compute(spec, candles, context);
        int n = candles.size();
        double[] high = new double[n];
        double[] low = new double[n];
        double[] close = new double[n];
        for (int i = 0; i < n; i++) {
            high[i] = candles.get(i).high().doubleValue();
            low[i] = candles.get(i).low().doubleValue();
            close[i] = candles.get(i).close().doubleValue();
        }
        double step = spec.value("step");
        double[] values = parabolicSar(high, low, close, step, Math.max(step, spec.value("maximum")));
        return new IndicatorResult(spec, List.of(new IndicatorLine("value", spec.label(), values, IndicatorLine.Style.DOTS)), 1);
    }

    /** The stop that follows the price, day by day: it speeds up with every new extreme and changes sides when it is touched. */
    static double[] parabolicSar(double[] high, double[] low, double[] close, double step, double maximum) {
        double[] sar = new double[close.length];
        if (sar.length > 0) sar[0] = Double.NaN;
        if (sar.length < 2) return sar;
        boolean rising = close[0] < close[1];
        double speed = step;
        double extreme = rising ? high[0] : low[0];
        sar[1] = rising ? low[0] : high[0];
        for (int i = 2; i < sar.length; i++) {
            double next = sar[i - 1] + speed * (extreme - sar[i - 1]);
            if (rising ? low[i] < next : high[i] >= next) {
                next = extreme;
                extreme = rising ? low[i] : high[i];
                speed = step;
                rising = !rising;
            } else if (rising ? high[i] > extreme : low[i] < extreme) {
                extreme = rising ? high[i] : low[i];
                speed = Math.min(speed + step, maximum);
            }
            // The stop never lies inside the two candles before.
            sar[i] = rising ? Math.min(next, Math.min(low[i - 1], low[i - 2])) : Math.max(next, Math.max(high[i - 1], high[i - 2]));
        }
        return sar;
    }
}
