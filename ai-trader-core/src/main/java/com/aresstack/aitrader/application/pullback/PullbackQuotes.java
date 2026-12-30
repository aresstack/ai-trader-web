package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;

import java.time.Instant;
import java.util.function.Consumer;

/** Running prices of single listings. */
@FunctionalInterface
public interface PullbackQuotes {
    /**
     * @param previousClose close of the trading day before; null when unknown
     * @param high          highest price of the day; null when unknown
     * @param low           lowest price of the day; null when unknown
     * @param volume        units traded today; null when unknown
     */
    record Quote(double price, Double previousClose, Double open, Double high, Double low, Double volume, Instant at) { }

    /** Tells each new price until the subscription is closed, on any thread. */
    Subscription follow(Listing listing, Consumer<Quote> listener);

    static PullbackQuotes none() {
        return (listing, listener) -> () -> { };
    }
}
