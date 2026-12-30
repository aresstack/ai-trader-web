package com.aresstack.aitrader.analysis.known;

import com.aresstack.aitrader.analysis.indicator.IndicatorContext;
import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** What the indicators of the chart show. */
final class IndicatorAnswers {
    static final Map<String, Function<KnownCase, Map<String, ? extends Number>>> ALL =
            Map.of("indicator", IndicatorAnswers::indicator, "rsiOfCloses", IndicatorAnswers::rsiOfCloses);

    /** One invented day per line: day, open, high, low, close, volume and the index. */
    static final List<String[]> DAYS = KnownCase.lines("prices.csv").stream().map(line -> line.split(";")).toList();
    private static final List<Candle> CANDLES = DAYS.stream().map(day -> new Candle(LocalDate.parse(day[0]).atStartOfDay(ZoneOffset.UTC).toInstant(),
            new BigDecimal(day[1]), new BigDecimal(day[2]), new BigDecimal(day[3]), new BigDecimal(day[4]), new BigDecimal(day[5]))).toList();

    private IndicatorAnswers() {
    }

    private static IndicatorSpec spec(IndicatorType type, KnownCase known) {
        IndicatorSpec spec = IndicatorSpec.of(type);
        for (var parameter : type.parameters()) if (known.has(parameter.key())) spec = spec.with(parameter.key(), known.real(parameter.key()));
        return spec;
    }

    /** Every line at the bar of the case, in a chart that shows all days. */
    private static Map<String, Double> indicator(KnownCase known) {
        IndicatorResult result = new Ta4jIndicatorEngine().compute(spec(IndicatorType.valueOf(known.text("kind")), known), CANDLES,
                new IndicatorContext(CANDLES, ZoneOffset.UTC));
        int bar = known.whole("bar");
        Map<String, Double> answers = new HashMap<>();
        for (IndicatorLine line : result.lines()) {
            if (Double.isNaN(line.at(bar))) continue;
            answers.put(line.key(), line.at(bar));
            // The Supertrend is one line in two colours.
            answers.put("line", line.at(bar));
        }
        return answers;
    }

    private static Map<String, Double> rsiOfCloses(KnownCase known) {
        List<Candle> candles = new ArrayList<>();
        for (double close : known.reals("closes")) {
            BigDecimal price = BigDecimal.valueOf(close);
            candles.add(new Candle(CANDLES.get(candles.size()).time(), price, price, price, price, 0));
        }
        IndicatorLine line = new Ta4jIndicatorEngine().compute(spec(IndicatorType.RSI, known), candles).line("value").orElseThrow();
        int period = known.whole("period");
        return Map.of("first", line.at(period), "second", line.at(period + 1), "last", line.at(line.length() - 1));
    }
}
