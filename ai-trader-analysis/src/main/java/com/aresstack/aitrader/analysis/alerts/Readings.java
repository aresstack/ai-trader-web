package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Values of indicators for the alarms, from the engine that also draws them in the chart. */
final class Readings {
    private static final IndicatorEngine ENGINE = new Ta4jIndicatorEngine();

    private Readings() {
    }

    /** The indicator's main line, one value per candle; {@code NaN} where it has none yet. */
    static double[] line(IndicatorSpec spec, List<Candle> candles) {
        return ENGINE.compute(spec, candles).line("value").map(IndicatorLine::values).orElse(new double[0]);
    }

    /** Its value at the last candle; {@code NaN} without enough candles. */
    static double last(IndicatorSpec spec, List<Candle> candles) {
        double[] line = line(spec, candles);
        return line.length == 0 ? Double.NaN : line[line.length - 1];
    }

    /** The finished candles and one more that closes at this price. */
    static List<Candle> closing(List<Candle> closed, double price) {
        List<Candle> candles = new ArrayList<>(closed);
        Candle last = closed.getLast();
        BigDecimal at = BigDecimal.valueOf(price);
        candles.add(new Candle(last.time().plusSeconds(1), at, at, at, at, 0));
        return candles;
    }

    /** So many of the newest candles, which is all an indicator has to be told. */
    static List<Candle> newest(List<Candle> candles, int count) {
        return candles.size() <= count ? candles : candles.subList(candles.size() - count, candles.size());
    }

    /** "Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle"; empty while too little is measured about this signal. */
    static String record(Supplier<Evidence> evidence, Alert alert, String signal) {
        Evidence measured = evidence.get();
        if (measured == null) return "";
        Situation situation = alert.instrument() == null ? Situation.ANY : measured.situation(alert.instrument().isin());
        return measured.closest(signal, situation).filter(report -> report.headline().enough()).map(EvidenceText::brief).orElse("");
    }
}
