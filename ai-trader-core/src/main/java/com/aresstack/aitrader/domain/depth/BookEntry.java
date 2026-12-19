package com.aresstack.aitrader.domain.depth;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * One line of a market order book side as the provider delivers it. A line is not assumed to be
 * an aggregated price level; several lines may share a price.
 *
 * <p>An empty {@code price} marks an unpriced entry (market order). Providers that encode this as
 * a numeric zero must translate it in their adapter.
 *
 * @param side        book side the entry belongs to
 * @param price       limit price, empty for an unpriced entry
 * @param size        quantity, never negative
 * @param time        provider time of the entry, if delivered
 * @param marketMaker market maker or participant id, if delivered
 * @param orderCount  number of orders behind the entry, if delivered
 */
public record BookEntry(BookSide side, Optional<BigDecimal> price, BigDecimal size,
                        Optional<Instant> time, Optional<String> marketMaker, OptionalInt orderCount) {
    public BookEntry {
        Objects.requireNonNull(side, "side");
        price = price == null ? Optional.empty() : price;
        Objects.requireNonNull(size, "size");
        if (size.signum() < 0) throw new IllegalArgumentException("Book entry size must not be negative.");
        time = time == null ? Optional.empty() : time;
        marketMaker = marketMaker == null ? Optional.empty() : marketMaker.filter(value -> !value.isBlank());
        orderCount = orderCount == null ? OptionalInt.empty() : orderCount;
    }

    public static BookEntry priced(BookSide side, BigDecimal price, BigDecimal size) {
        return new BookEntry(side, Optional.of(Objects.requireNonNull(price, "price")), size,
                Optional.empty(), Optional.empty(), OptionalInt.empty());
    }

    public static BookEntry unpriced(BookSide side, BigDecimal size) {
        return new BookEntry(side, Optional.empty(), size, Optional.empty(), Optional.empty(), OptionalInt.empty());
    }

    public BookEntry at(Instant value) {
        return new BookEntry(side, price, size, Optional.ofNullable(value), marketMaker, orderCount);
    }

    public BookEntry withMarketMaker(String value) {
        return new BookEntry(side, price, size, time, Optional.ofNullable(value), orderCount);
    }

    public boolean unpriced() {
        return price.isEmpty();
    }

    /** Identity of an aggregated line for incremental changes: side, price and market maker. */
    public Key key() {
        return new Key(side, price.map(BigDecimal::stripTrailingZeros), marketMaker);
    }

    /** Price comparison ignores the scale, so 10.0 and 10.00 address the same line. */
    public record Key(BookSide side, Optional<BigDecimal> price, Optional<String> marketMaker) {
        public Key {
            Objects.requireNonNull(side, "side");
            price = price == null ? Optional.empty() : price.map(BigDecimal::stripTrailingZeros);
            marketMaker = marketMaker == null ? Optional.empty() : marketMaker;
        }
    }
}
