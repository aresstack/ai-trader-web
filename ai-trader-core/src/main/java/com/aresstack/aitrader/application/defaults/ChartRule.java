package com.aresstack.aitrader.application.defaults;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;

/** Default range, period and renderer for a new chart; a blank type matches every instrument. */
public record ChartRule(String instrumentType, ChartRange range, AggregationPeriod period, ChartStyle style) {
    public ChartRule {
        instrumentType = instrumentType == null ? "" : instrumentType.strip();
        range = range == null ? ChartRange.DEFAULT : range;
        period = period != null && range.periods().contains(period) ? period
                : range == ChartRange.DEFAULT ? ChartRange.DEFAULT_PERIOD : range.periods().get(0);
        style = style == null ? ChartStyle.CANDLESTICK : style;
    }

    boolean matches(Instrument instrument) {
        return instrumentType.isEmpty() || (instrument != null && instrumentType.equalsIgnoreCase(instrument.type()));
    }
}
