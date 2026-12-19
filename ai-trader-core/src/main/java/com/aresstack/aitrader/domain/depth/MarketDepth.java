package com.aresstack.aitrader.domain.depth;

import com.aresstack.aitrader.domain.Listing;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only view of the market order book (level 2) of one listing. Not the history of own
 * orders.
 *
 * @param listing    listing the book belongs to
 * @param status     whether depth is present
 * @param bids       ordered and accumulated bid lines
 * @param asks       ordered and accumulated ask lines
 * @param quality    provider quality, e.g. realtime or delayed
 * @param receivedAt time of the last applied update, if any
 */
public record MarketDepth(Listing listing, DepthStatus status, List<DepthRow> bids, List<DepthRow> asks,
                          String quality, Optional<Instant> receivedAt) {
    public MarketDepth {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(status, "status");
        bids = bids == null ? List.of() : List.copyOf(bids);
        asks = asks == null ? List.of() : List.copyOf(asks);
        if (status != DepthStatus.AVAILABLE && (!bids.isEmpty() || !asks.isEmpty())) {
            throw new IllegalArgumentException("Only available depth may contain book lines.");
        }
        quality = quality == null || quality.isBlank() ? "unknown" : quality;
        receivedAt = receivedAt == null ? Optional.empty() : receivedAt;
    }

    public static MarketDepth pending(Listing listing) {
        return new MarketDepth(listing, DepthStatus.PENDING, List.of(), List.of(), null, Optional.empty());
    }

    public List<DepthRow> side(BookSide side) {
        return side == BookSide.BID ? bids : asks;
    }

    /** Number of display rows: the longer of both sides. */
    public int levels() {
        return Math.max(bids.size(), asks.size());
    }
}
