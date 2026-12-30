package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The single trades of a venue as a list shows them: newest first.
 *
 * @param rows         every trade; an entry without pieces is only a price and is left out where others have some
 * @param volume       sum of all known trade sizes
 * @param vwap         volume-weighted average price of the trades with a known size
 * @param usual        the pieces of the trade in the middle, neither small nor large
 * @param largeFrom    from how many pieces on a trade stands out; empty while there are too few to tell
 * @param largest      the pieces of the largest trade
 * @param since        from when on trades were asked for
 * @param incomplete   provider entries without a usable time or price
 * @param cutOff       older trades of the chosen time are missing, because the provider sends only so many at once
 */
public record TimeAndSalesView(Listing listing, List<Row> rows, BigDecimal volume, Optional<BigDecimal> vwap, Optional<BigDecimal> usual,
                               Optional<BigDecimal> largeFrom, BigDecimal largest, Instant since, int incomplete, boolean cutOff, Instant receivedAt) {
    /** Below this amount, in whatever currency, nobody would call a trade large. */
    private static final BigDecimal WORTH = BigDecimal.valueOf(1000);

    public TimeAndSalesView {
        Objects.requireNonNull(listing, "listing");
        rows = rows == null ? List.of() : List.copyOf(rows);
        Objects.requireNonNull(volume, "volume");
        vwap = vwap == null ? Optional.empty() : vwap;
        usual = usual == null ? Optional.empty() : usual;
        largeFrom = largeFrom == null ? Optional.empty() : largeFrom;
        largest = largest == null ? BigDecimal.ZERO : largest;
        Objects.requireNonNull(since, "since");
        Objects.requireNonNull(receivedAt, "receivedAt");
    }

    public List<Row> rows(TradeFilter filter) {
        return filter.all() ? rows : rows.stream().filter(row -> filter.shows(this, row)).toList();
    }

    public Optional<Instant> lastTrade() {
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst().time());
    }

    /** Whether a trade stands out: several times what is usual here, and among the few largest. */
    public boolean large(Row row) {
        return largeFrom.isPresent() && row.size() != null && row.size().compareTo(largeFrom.get()) >= 0 && row.value().compareTo(WORTH) >= 0;
    }

    /** How large a trade is beside the others, 0 to 1; everything that stands out is 1. */
    public double weight(Row row) {
        BigDecimal full = largeFrom.orElse(largest);
        return row.size() == null || full.signum() <= 0 ? 0 : Math.min(1, row.size().doubleValue() / full.doubleValue());
    }

    /**
     * Price move against the trade delivered just before it. This is a tick direction, not who was in a hurry;
     * for that see {@link Row#side()}.
     */
    public enum Direction { UP, DOWN, UNCHANGED, FIRST }

    /**
     * One trade.
     *
     * @param change price difference to the trade before; null for the first
     * @param side   who was in a hurry, as far as the price tells
     * @param vwap   running VWAP of the trades up to and including this one
     */
    public record Row(Instant time, BigDecimal price, BigDecimal size, BigDecimal change, Direction direction, TradeSide side, BigDecimal vwap) {
        public Row {
            Objects.requireNonNull(time, "time");
            Objects.requireNonNull(price, "price");
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(side, "side");
        }

        /** What changed hands, in the currency of the venue; zero when the pieces are unknown. */
        public BigDecimal value() {
            return size == null ? BigDecimal.ZERO : price.multiply(size);
        }
    }
}
