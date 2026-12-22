package com.aresstack.aitrader.domain.trading.data;

import com.aresstack.aitrader.domain.Candle;

import java.util.Objects;

/**
 * One candle with what a signal needs to know about it. An unfinished candle may update the chart
 * but never confirms a closing-price signal.
 *
 * @param closed   whether the interval is over and the close is final
 * @param revision 0 for the first delivery; each later correction by the provider counts up
 */
public record Bar(Candle candle, boolean closed, int revision) {
    public Bar {
        Objects.requireNonNull(candle, "candle");
    }

    public static Bar closed(Candle candle) {
        return new Bar(candle, true, 0);
    }
}
