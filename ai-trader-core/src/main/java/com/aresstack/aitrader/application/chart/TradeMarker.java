package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.util.List;

/**
 * One drawable mark of own trading activity on a price chart.
 *
 * <p>Like the original Pro-Trader, items at the same price are merged: open orders of the same
 * kind and side, all positions of the instrument (weighted average entry), and executions of
 * one side within one candle at one price. Price lines ({@link Kind#isLine()}) span the chart
 * and carry no candle; executions sit on the candle whose interval contains the fill time.
 *
 * @param quantity    total open quantity, net position size or executed quantity; {@code null}
 *                    when an order did not report its open quantity
 * @param candleIndex index into the candle list the markers were built for, {@code -1} for lines
 * @param sources     the orders, executions or positions merged into this marker, for details
 * @param stale       the order data behind the marker is no longer updated and may be outdated
 */
public record TradeMarker(Kind kind, OrderDraft.Side side, BigDecimal price, BigDecimal quantity,
                          int candleIndex, List<Object> sources, boolean stale) {
    public enum Kind {
        LIMIT_ORDER(true), STOP_ORDER(true), POSITION_ENTRY(true), EXECUTION(false);

        private final boolean line;

        Kind(boolean line) {
            this.line = line;
        }

        public boolean isLine() {
            return line;
        }
    }

    public TradeMarker {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }

    /** A marker from current data. */
    public TradeMarker(Kind kind, OrderDraft.Side side, BigDecimal price, BigDecimal quantity,
                       int candleIndex, List<Object> sources) {
        this(kind, side, price, quantity, candleIndex, sources, false);
    }

    public <T> List<T> sources(Class<T> type) {
        return sources.stream().filter(type::isInstance).map(type::cast).toList();
    }
}
