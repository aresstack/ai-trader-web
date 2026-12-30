package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.application.timesales.TimeAndSalesView.Direction;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Turns the delivered trades into the rows of a list.
 *
 * <p>Trades of the same moment stay in the order in which they were delivered. Nothing is deduplicated: equal time, price and
 * size may be two real trades.
 *
 * <p>Who was in a hurry is a conclusion. Where bid and ask were seen before the trade, the closer one tells. Else a trade above
 * the one before counts as bought and one below as sold; at the same price it is as before.
 */
public final class TimeAndSalesProjection {
    /** Below so many trades nothing is usual yet. */
    private static final int ENOUGH = 20;
    /** So many times the usual, and among the largest three in a hundred. */
    private static final BigDecimal TIMES = BigDecimal.valueOf(5);
    private static final double TOP = 0.97;

    private TimeAndSalesProjection() {
    }

    public static TimeAndSalesView project(TickHistorySnapshot snapshot, QuoteTrail quotes) {
        return project(snapshot, snapshot.ticks(), quotes, snapshot.request().start());
    }

    /** @param since earlier trades are left out: a list of the last ten minutes stays one while the window is open for hours */
    public static TimeAndSalesView project(TickHistorySnapshot snapshot, QuoteTrail quotes, Instant since) {
        return project(snapshot, snapshot.ticks().stream().filter(trade -> !trade.time().isBefore(since)).toList(), quotes, since);
    }

    private static TimeAndSalesView project(TickHistorySnapshot snapshot, List<TradeTick> sent, QuoteTrail quotes, Instant since) {
        boolean some = sent.stream().anyMatch(TimeAndSalesProjection::sized);
        List<TradeTick> trades = sent.stream().filter(trade -> !some || sized(trade)).sorted(Comparator.comparing(TradeTick::time)).toList();
        List<TimeAndSalesView.Row> rows = new ArrayList<>(trades.size());
        List<BigDecimal> sizes = new ArrayList<>(trades.size());
        BigDecimal volume = BigDecimal.ZERO, turnover = BigDecimal.ZERO, before = null, vwap = null;
        TradeSide side = TradeSide.UNKNOWN;
        for (TradeTick trade : trades) {
            BigDecimal change = before == null ? null : trade.price().subtract(before);
            Direction direction = change == null ? Direction.FIRST : change.signum() > 0 ? Direction.UP : change.signum() < 0 ? Direction.DOWN : Direction.UNCHANGED;
            TradeSide seen = quotes.side(trade);
            side = seen != TradeSide.UNKNOWN ? seen : direction == Direction.UP ? TradeSide.BUYER : direction == Direction.DOWN ? TradeSide.SELLER : side;
            if (sized(trade)) {
                sizes.add(trade.size());
                volume = volume.add(trade.size());
                turnover = turnover.add(trade.size().multiply(trade.price()));
                vwap = turnover.divide(volume, MathContext.DECIMAL64);
            }
            rows.add(new TimeAndSalesView.Row(trade.time(), trade.price(), sized(trade) ? trade.size() : null, change, direction, side, vwap));
            before = trade.price();
        }
        Collections.reverse(rows);
        Collections.sort(sizes);
        Optional<BigDecimal> usual = sizes.isEmpty() ? Optional.empty() : Optional.of(sizes.get(sizes.size() / 2));
        Optional<BigDecimal> large = sizes.size() < ENOUGH ? Optional.empty()
                : usual.map(middle -> middle.multiply(TIMES).max(sizes.get((int) (sizes.size() * TOP))));
        return new TimeAndSalesView(snapshot.listing(), rows, volume, Optional.ofNullable(vwap), usual, large, sizes.isEmpty() ? BigDecimal.ZERO : sizes.getLast(),
                since, snapshot.incomplete(), snapshot.limitReached() && sent.size() == snapshot.ticks().size(), snapshot.receivedAt());
    }

    private static boolean sized(TradeTick trade) {
        return trade.size() != null && trade.size().signum() > 0;
    }
}
