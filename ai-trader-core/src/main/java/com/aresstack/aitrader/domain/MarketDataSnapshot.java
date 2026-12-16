package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public record MarketDataSnapshot(Listing listing, String quality,
                                 Optional<Quote> last, Optional<Quote> bid,
                                 Optional<Quote> ask, Optional<BigDecimal> previousClose,
                                 Optional<BigDecimal> open, Optional<BigDecimal> high,
                                 Optional<BigDecimal> low, Optional<BigDecimal> dayVolume,
                                 Instant receivedAt) {
    public MarketDataSnapshot {
        Objects.requireNonNull(listing, "listing");
        quality = quality == null ? "unknown" : quality;
        last = safe(last); bid = safe(bid); ask = safe(ask);
        previousClose = safe(previousClose); open = safe(open);
        high = safe(high); low = safe(low); dayVolume = safe(dayVolume);
        Objects.requireNonNull(receivedAt, "receivedAt");
    }

    private static <T> Optional<T> safe(Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }

    public record Quote(BigDecimal price, BigDecimal size, Instant time) {
        public Quote {
            Objects.requireNonNull(price, "price");
        }
    }
}
