package com.aresstack.aitrader.analysis.live;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.time.ZoneId;
import java.util.List;

/**
 * The candles of one chart from two streams: the server's aggregate lists and the trades of the
 * market-data stream. It decides which of the two is newer, which {@link LiveCandles} alone cannot.
 *
 * <p>A trade that arrives moves the open candle. A server list replaces everything, and the
 * remembered trade is laid over it again only as far as it is known to be newer than the list:
 * fully while the server's open candle has not changed since the trade arrived, or when the trade
 * lies beyond the list's last interval or outside the open candle's range (then the list cannot
 * contain it). Otherwise the server's candle stands as it is. A trade older than the one already
 * seen changes nothing. The candles it returns are filled to one candle per interval
 * ({@link CandleGrid}). One instance per chart, one thread.
 */
public final class LiveSeries {
    private List<Candle> server;
    private List<Candle> candles = List.of();
    private MarketDataSnapshot.Quote trade;
    private boolean tradeAfterServer;

    /** Forget lists and trade, for another listing or period. */
    public void reset() {
        server = null;
        candles = List.of();
        trade = null;
        tradeAfterServer = false;
    }

    public List<Candle> candles() {
        return candles;
    }

    /** A new aggregate list of the server; returns the candles to show. */
    public List<Candle> server(List<Candle> list, AggregationPeriod period, ZoneId zone) {
        List<Candle> next = List.copyOf(list);
        if (server == null || !last(server).equals(last(next))) tradeAfterServer = false;
        server = next;
        candles = CandleGrid.fill(tradeAfterServer ? LiveCandles.apply(next, period, zone, trade) : cautious(next, period, zone), period, zone);
        return candles;
    }

    /**
     * A trade of the market-data stream; returns the candles to show, the same instance when
     * nothing changed. Before the first server list a trade is only remembered, so no candle is
     * invented without history.
     */
    public List<Candle> trade(MarketDataSnapshot.Quote next, AggregationPeriod period, ZoneId zone) {
        if (next == null || next.time() == null || next.equals(trade)) return candles;
        if (trade != null && next.time().isBefore(trade.time())) return candles;
        trade = next;
        tradeAfterServer = true;
        if (server != null) candles = CandleGrid.fill(LiveCandles.apply(candles, period, zone, next), period, zone);
        return candles;
    }

    /** The remembered trade over a list whose open candle may already contain a newer trade. */
    private List<Candle> cautious(List<Candle> list, AggregationPeriod period, ZoneId zone) {
        if (trade == null || period == null || list.isEmpty()) return list;
        if (LiveCandles.afterLastInterval(list, period, trade)) return LiveCandles.apply(list, period, zone, trade);
        Candle last = list.get(list.size() - 1);
        if (trade.time().isBefore(last.time())) return list;
        boolean unknownToServer = trade.price().compareTo(last.high()) > 0 || trade.price().compareTo(last.low()) < 0;
        if (unknownToServer) return LiveCandles.apply(list, period, zone, trade);
        return list;
    }

    private static Object last(List<Candle> list) {
        return list.isEmpty() ? List.of() : list.get(list.size() - 1);
    }
}
