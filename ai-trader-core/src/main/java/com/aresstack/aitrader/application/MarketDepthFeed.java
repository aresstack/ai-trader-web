package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.depth.MarketDepth;
import com.aresstack.aitrader.domain.depth.MarketDepthBook;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Turn provider depth updates into normalised views. Each subscription owns a fresh
 * {@link MarketDepthBook}, so a listing change or resubscription never sees stale lines. A feed
 * error or an inconsistent update discards the book and reports it as interrupted; callbacks
 * after closing are dropped.
 */
public final class MarketDepthFeed {
    public static final int DEFAULT_LEVELS = 10;

    private MarketDepthFeed() {
    }

    public static Subscription subscribe(MarketDataPort port, Listing listing, int levels,
                                         Consumer<MarketDepth> onDepth, Consumer<Throwable> onError) {
        Objects.requireNonNull(port, "port");
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(onDepth, "onDepth");
        Objects.requireNonNull(onError, "onError");
        if (levels < 1) throw new IllegalArgumentException("At least one depth level is required.");
        Session session = new Session(listing, onDepth, onError);
        Subscription upstream = port.subscribeDepth(listing, levels, session::accept, session::fail);
        return () -> {
            session.close();
            upstream.close();
        };
    }

    private static final class Session {
        private final MarketDepthBook book;
        private final Consumer<MarketDepth> onDepth;
        private final Consumer<Throwable> onError;
        private boolean closed;
        private boolean failed;

        private Session(Listing listing, Consumer<MarketDepth> onDepth, Consumer<Throwable> onError) {
            this.book = new MarketDepthBook(listing);
            this.onDepth = onDepth;
            this.onError = onError;
        }

        /** Delivers under the lock so views keep the order of the provider updates. */
        private synchronized void accept(MarketDepthUpdate update) {
            if (closed || failed) return;
            MarketDepth view;
            try {
                view = book.apply(update);
            } catch (RuntimeException inconsistent) {
                fail(inconsistent);
                return;
            }
            onDepth.accept(view);
        }

        private synchronized void fail(Throwable failure) {
            if (closed || failed) return;
            failed = true;
            onDepth.accept(book.interrupt());
            onError.accept(failure);
        }

        private synchronized void close() {
            closed = true;
        }
    }
}
