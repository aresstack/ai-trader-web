package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Complete list of trades the provider currently delivers for a request, in delivery order.
 *
 * @param incomplete entries the provider sent without a usable time or price; they are not shown
 *                   as trades but counted so the view can say that something was left out
 */
public record TickHistorySnapshot(Listing listing, TickHistoryRequest request, List<TradeTick> ticks,
                                  int incomplete, Instant receivedAt) {
    public TickHistorySnapshot {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(request, "request");
        ticks = ticks == null ? List.of() : List.copyOf(ticks);
        if (incomplete < 0) throw new IllegalArgumentException("Incomplete count must not be negative.");
        Objects.requireNonNull(receivedAt, "receivedAt");
    }

    /** The provider returned as many entries as requested; older trades of the window may be missing. */
    public boolean limitReached() {
        return ticks.size() + incomplete >= request.limit();
    }
}
