package com.aresstack.aitrader.analysis.live;

import com.aresstack.aitrader.analysis.drawing.TradingTimeAxis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Folds live trades into the candle list of a chart, so a candle changes while its interval
 * is running instead of waiting for the next history update. The server's aggregate list stays
 * the truth: a trade inside the open candle's interval only moves high, low and close and
 * leaves the volume to the server (nothing is counted twice); a trade after the last interval
 * opens a new candle with the trade as all four prices and its size as volume, which the next
 * server list replaces; a trade without a time or older than the open candle changes nothing,
 * so no candle is ever invented. Pure, without a toolkit, for tests.
 */
public final class LiveCandles {
    private LiveCandles() {
    }

    /** Start of the interval that contains the time; intraday periods align on the epoch, days on the local day. */
    public static Instant intervalStart(Instant time, AggregationPeriod period, ZoneId zone) {
        if (period == AggregationPeriod.ONE_DAY) {
            return time.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant();
        }
        long millis = TradingTimeAxis.duration(period).toMillis();
        return Instant.ofEpochMilli(Math.floorDiv(time.toEpochMilli(), millis) * millis);
    }

    /**
     * The candles with the trade folded in; the same list instance when the trade changes
     * nothing (no time, older than the open candle, or identical prices).
     */
    public static List<Candle> apply(List<Candle> candles, AggregationPeriod period, ZoneId zone, MarketDataSnapshot.Quote trade) {
        return apply(candles, period, zone, trade, false);
    }

    /**
     * As above, for a caller that knows where its last candle comes from. A flat candle without
     * volume can be a real one (an index, a quote without a size), so a filler of the candle grid
     * is never guessed from the prices: only with {@code lastIsFiller} does the trade open the
     * last candle with its own price and size instead of keeping the filler's open.
     */
    public static List<Candle> apply(List<Candle> candles, AggregationPeriod period, ZoneId zone, MarketDataSnapshot.Quote trade,
            boolean lastIsFiller) {
        if (trade == null || trade.time() == null || trade.price() == null || period == null) return candles;
        Duration length = TradingTimeAxis.duration(period);
        if (candles.isEmpty()) {
            return List.of(opened(trade, period, zone));
        }
        Candle last = candles.get(candles.size() - 1);
        if (trade.time().isBefore(last.time())) return candles;
        List<Candle> result = new ArrayList<>(candles);
        if (trade.time().isBefore(last.time().plus(length))) {
            // A filler of the candle grid is no trade: the first real trade opens the candle.
            Candle updated = lastIsFiller
                    ? new Candle(last.time(), trade.price(), trade.price(), trade.price(), trade.price(), trade.size() == null ? BigDecimal.ZERO : trade.size())
                    : new Candle(last.time(), last.open(), last.high().max(trade.price()), last.low().min(trade.price()),
                    trade.price(), last.volume());
            if (updated.equals(last)) return candles;
            result.set(result.size() - 1, updated);
        } else {
            result.add(opened(trade, period, zone));
        }
        return List.copyOf(result);
    }

    /** True when the trade lies after the end of the last candle's interval, i.e. it would open a new candle. */
    public static boolean afterLastInterval(List<Candle> candles, AggregationPeriod period, MarketDataSnapshot.Quote trade) {
        if (trade == null || trade.time() == null || candles.isEmpty()) return trade != null && trade.time() != null;
        Candle last = candles.get(candles.size() - 1);
        return !trade.time().isBefore(last.time().plus(TradingTimeAxis.duration(period)));
    }

    private static Candle opened(MarketDataSnapshot.Quote trade, AggregationPeriod period, ZoneId zone) {
        BigDecimal volume = trade.size() == null ? BigDecimal.ZERO : trade.size();
        return new Candle(intervalStart(trade.time(), period, zone), trade.price(), trade.price(), trade.price(), trade.price(), volume);
    }
}
