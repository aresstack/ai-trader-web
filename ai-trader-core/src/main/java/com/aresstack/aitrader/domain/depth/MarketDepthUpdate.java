package com.aresstack.aitrader.domain.depth;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** What a provider reports for the market order book of a subscribed listing. */
public sealed interface MarketDepthUpdate {
    Instant receivedAt();

    /** Complete replacement of both sides; lines missing from it are deleted. */
    record Snapshot(List<BookEntry> bids, List<BookEntry> asks, String quality, Instant receivedAt)
            implements MarketDepthUpdate {
        public Snapshot {
            bids = List.copyOf(Objects.requireNonNull(bids, "bids"));
            asks = List.copyOf(Objects.requireNonNull(asks, "asks"));
            Objects.requireNonNull(receivedAt, "receivedAt");
        }
    }

    /** Incremental changes on top of the last snapshot, applied in order. */
    record Changes(List<MarketDepthChange> changes, Instant receivedAt) implements MarketDepthUpdate {
        public Changes {
            changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
            Objects.requireNonNull(receivedAt, "receivedAt");
        }
    }

    /** The provider answered without book sides, e.g. missing rights or no depth at the venue. */
    record NotProvided(String quality, Instant receivedAt) implements MarketDepthUpdate {
        public NotProvided {
            Objects.requireNonNull(receivedAt, "receivedAt");
        }
    }
}
