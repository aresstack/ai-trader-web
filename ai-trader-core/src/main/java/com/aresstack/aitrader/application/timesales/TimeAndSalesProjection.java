package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Turn the delivered trade list into display rows.
 *
 * <p>Price change and VWAP follow the delivery order and use every delivered trade; the minimum
 * size only hides rows afterwards. Nothing is deduplicated: equal time, price and size may be two
 * real trades. The newest trade comes first by reversing the delivery order, not by re-sorting
 * equal timestamps.
 */
public final class TimeAndSalesProjection {
    private TimeAndSalesProjection() {
    }

    /** @param minimumSize rows below this size are hidden; null or zero shows every trade */
    public static TimeAndSalesView project(TickHistorySnapshot snapshot, BigDecimal minimumSize) {
        BigDecimal threshold = minimumSize == null || minimumSize.signum() <= 0 ? null : minimumSize;
        List<TimeAndSalesView.Row> rows = new ArrayList<>();
        BigDecimal volume = BigDecimal.ZERO;
        BigDecimal turnover = BigDecimal.ZERO;
        BigDecimal previousPrice = null;
        Instant latest = null;
        int withoutSize = 0;
        for (TradeTick tick : snapshot.ticks()) {
            BigDecimal change = previousPrice == null ? null : tick.price().subtract(previousPrice);
            TimeAndSalesView.Direction direction = change == null ? TimeAndSalesView.Direction.FIRST
                    : switch (change.signum()) {
                        case 1 -> TimeAndSalesView.Direction.UP;
                        case -1 -> TimeAndSalesView.Direction.DOWN;
                        default -> TimeAndSalesView.Direction.UNCHANGED;
                    };
            boolean outOfOrder = latest != null && tick.time().isBefore(latest);
            if (latest == null || tick.time().isAfter(latest)) latest = tick.time();
            BigDecimal size = tick.size();
            if (size == null) {
                withoutSize++;
            } else if (size.signum() > 0) {
                volume = volume.add(size);
                turnover = turnover.add(size.multiply(tick.price()));
            }
            BigDecimal vwap = volume.signum() > 0 ? turnover.divide(volume, MathContext.DECIMAL64) : null;
            if (threshold == null || (size != null && size.compareTo(threshold) >= 0)) {
                rows.add(new TimeAndSalesView.Row(tick.time(), tick.price(), size, change, direction, vwap, outOfOrder));
            }
            previousPrice = tick.price();
        }
        Collections.reverse(rows);
        Optional<BigDecimal> vwap = volume.signum() > 0
                ? Optional.of(turnover.divide(volume, MathContext.DECIMAL64)) : Optional.empty();
        return new TimeAndSalesView(snapshot.listing(), rows, snapshot.ticks().size(), volume, vwap,
                Optional.ofNullable(latest), snapshot.incomplete(), withoutSize, snapshot.limitReached(),
                snapshot.receivedAt());
    }
}
