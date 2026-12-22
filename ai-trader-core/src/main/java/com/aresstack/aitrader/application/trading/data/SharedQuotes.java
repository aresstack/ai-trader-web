package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * One quote stream per listing for every reader of the trading system. A late reader gets the
 * latest value at once; the provider stream ends with the last reader. A stream that breaks off
 * stays registered: its readers receive the last value marked stale and the stream is opened
 * again by {@link #resume()}, so nobody has to subscribe twice after a reconnect.
 *
 * <p>{@code onError} of a reader reports only that the stream could not be opened; an
 * interruption arrives as a stale snapshot.
 */
final class SharedQuotes implements AutoCloseable {
    private record Reader(Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError) {
    }

    private final class Topic {
        final Listing listing;
        final List<Reader> readers = new ArrayList<>();
        Subscription stream;
        MarketDataSnapshot latest;
        boolean broken;

        Topic(Listing listing) {
            this.listing = listing;
        }
    }

    private final MarketDataPort port;
    private final QuoteReading reading;
    private final Map<String, Topic> topics = new HashMap<>();
    private boolean closed;

    SharedQuotes(MarketDataPort port, QuoteReading reading) {
        this.port = port;
        this.reading = reading;
    }

    /** The current quote: from the running stream when there is one, otherwise read once. */
    QuoteSnapshot current(Listing listing) {
        synchronized (this) {
            Topic topic = topics.get(listing.id().value());
            if (topic != null && topic.latest != null) return reading.of(topic.latest, !topic.broken);
        }
        try {
            return reading.of(port.load(listing), true);
        } catch (RuntimeException failure) {
            return reading.unavailable(listing, reason(failure));
        }
    }

    /** The provider's quality marker of a listing, when a stream already delivered one. */
    synchronized Optional<DataQuality> qualityHint(Listing listing) {
        Topic topic = topics.get(listing.id().value());
        return topic == null || topic.latest == null ? Optional.empty() : Optional.of(reading.quality(topic.latest.quality()));
    }

    synchronized Subscription follow(Listing listing, Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError) {
        Reader reader = new Reader(onQuote, onError == null ? ignored -> { } : onError);
        Topic topic = topics.computeIfAbsent(listing.id().value(), key -> new Topic(listing));
        topic.readers.add(reader);
        if (topic.stream == null) {
            open(topic);
        } else if (topic.latest != null) {
            deliver(reader, reading.of(topic.latest, !topic.broken));
        }
        return () -> leave(topic, reader);
    }

    /** Open every broken stream again, e.g. after a reconnect. */
    synchronized void resume() {
        if (closed) return;
        for (Topic topic : List.copyOf(topics.values())) {
            if (topic.broken || topic.stream == null) open(topic);
        }
    }

    /** The connection is gone: every reader learns that its value is the last known one. */
    synchronized void interrupted() {
        for (Topic topic : topics.values()) broke(topic, null);
    }

    synchronized int streams() {
        return (int) topics.values().stream().filter(topic -> topic.stream != null && !topic.broken).count();
    }

    synchronized int topics() {
        return topics.size();
    }

    /** Call with the lock held. */
    private void open(Topic topic) {
        Subscription previous = topic.stream;
        topic.stream = null;
        if (previous != null) closeQuietly(previous);
        topic.broken = false;
        try {
            topic.stream = port.subscribe(topic.listing, snapshot -> accept(topic, snapshot), failure -> broke(topic, failure));
        } catch (RuntimeException failure) {
            topic.broken = true;
            QuoteSnapshot value = topic.latest == null ? reading.unavailable(topic.listing, reason(failure)) : reading.of(topic.latest, false);
            for (Reader reader : List.copyOf(topic.readers)) {
                deliver(reader, value);
                try {
                    reader.onError().accept(failure);
                } catch (RuntimeException ignored) {
                    // A reader's own failure is not the feed's.
                }
            }
        }
    }

    private synchronized void accept(Topic topic, MarketDataSnapshot snapshot) {
        if (closed || topics.get(topic.listing.id().value()) != topic) return;
        topic.latest = snapshot;
        topic.broken = false;
        QuoteSnapshot value = reading.of(snapshot, true);
        for (Reader reader : List.copyOf(topic.readers)) deliver(reader, value);
    }

    private synchronized void broke(Topic topic, Throwable failure) {
        if (closed || topic.broken) return;
        topic.broken = true;
        QuoteSnapshot value = topic.latest == null
                ? reading.unavailable(topic.listing, failure == null ? QuoteReading.INTERRUPTED : reason(failure))
                : reading.of(topic.latest, false);
        for (Reader reader : List.copyOf(topic.readers)) deliver(reader, value);
    }

    private void leave(Topic topic, Reader reader) {
        Subscription stream = null;
        synchronized (this) {
            topic.readers.remove(reader);
            if (topic.readers.isEmpty() && topics.get(topic.listing.id().value()) == topic) {
                topics.remove(topic.listing.id().value());
                stream = topic.stream;
                topic.stream = null;
            }
        }
        if (stream != null) closeQuietly(stream);
    }

    private static void deliver(Reader reader, QuoteSnapshot value) {
        try {
            reader.onQuote().accept(value);
        } catch (RuntimeException ignored) {
            // One failing reader must not stop the others.
        }
    }

    static String reason(Throwable failure) {
        return failure == null || failure.getMessage() == null ? "Abruf fehlgeschlagen." : failure.getMessage();
    }

    static void closeQuietly(Subscription subscription) {
        try {
            subscription.close();
        } catch (RuntimeException ignored) {
            // Nothing more to receive either way.
        }
    }

    @Override public void close() {
        List<Subscription> streams = new ArrayList<>();
        synchronized (this) {
            closed = true;
            for (Topic topic : topics.values()) {
                if (topic.stream != null) streams.add(topic.stream);
                topic.stream = null;
                topic.readers.clear();
            }
            topics.clear();
        }
        streams.forEach(SharedQuotes::closeQuietly);
    }
}
