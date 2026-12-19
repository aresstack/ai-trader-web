package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Display projection of one tick-history update: newest trade first.
 *
 * @param received   trades delivered by the provider in the window
 * @param volume     sum of all known trade sizes in the window, independent of the size filter
 * @param vwap       volume-weighted average price of the delivered trades with a known size
 * @param incomplete provider entries without a usable time or price
 * @param withoutSize delivered trades without a size; they do not count towards volume or VWAP
 * @param limitReached the provider returned as many entries as requested, older trades may be missing
 */
public record TimeAndSalesView(Listing listing, List<Row> rows, int received, BigDecimal volume,
                               Optional<BigDecimal> vwap, Optional<Instant> lastTrade, int incomplete,
                               int withoutSize, boolean limitReached, Instant receivedAt) {
    public TimeAndSalesView {
        Objects.requireNonNull(listing, "listing");
        rows = rows == null ? List.of() : List.copyOf(rows);
        Objects.requireNonNull(volume, "volume");
        vwap = vwap == null ? Optional.empty() : vwap;
        lastTrade = lastTrade == null ? Optional.empty() : lastTrade;
        Objects.requireNonNull(receivedAt, "receivedAt");
    }

    /** Trades hidden by the minimum size. */
    public int filtered() {
        return received - rows.size();
    }

    /**
     * Price move against the trade delivered just before it. This is a tick direction, not the
     * aggressor side: the provider does not say who initiated a trade.
     */
    public enum Direction { UP, DOWN, UNCHANGED, FIRST }

    /**
     * One displayed trade.
     *
     * @param change     price difference to the previously delivered trade; null for the first
     * @param vwap       running VWAP of the delivered trades up to and including this one
     * @param outOfOrder the provider delivered it after a trade with a later time
     */
    public record Row(Instant time, BigDecimal price, BigDecimal size, BigDecimal change,
                      Direction direction, BigDecimal vwap, boolean outOfOrder) {
        public Row {
            Objects.requireNonNull(time, "time");
            Objects.requireNonNull(price, "price");
            Objects.requireNonNull(direction, "direction");
        }
    }
}
