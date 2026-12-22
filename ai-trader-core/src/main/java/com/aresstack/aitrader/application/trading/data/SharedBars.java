package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One history stream per listing and request for every reader, assembled into a
 * {@link BarSeries} by a {@link BarAssembler}. Works like {@link SharedQuotes}: late readers get
 * the latest series, an interrupted stream delivers its series marked stale and is opened again
 * by {@link #resume()}.
 */
final class SharedBars implements AutoCloseable {
    private record Key(String listingId, HistoryRequest request) {
    }

    private record Reader(Consumer<BarSeries> onSeries, Consumer<Throwable> onError) {
    }

    private final class Topic {
        final Key key;
        final Listing listing;
        final HistoryRequest request;
        final BarAssembler assembler;
        final List<Reader> readers = new ArrayList<>();
        Subscription stream;
        BarSeries latest;
        boolean broken;

        Topic(Key key, Listing listing, HistoryRequest request) {
            this.key = key;
            this.listing = listing;
            this.request = request;
            this.assembler = new BarAssembler(listing, request.period(), calendars.apply(listing.exchangeId()), source);
        }
    }

    private final HistoricalDataPort port;
    private final Function<String, TradingCalendar> calendars;
    private final Function<Listing, DataQuality> quality;
    private final Clock clock;
    private final String source;
    private final Map<Key, Topic> topics = new HashMap<>();
    private boolean closed;

    /** @param quality the quality of fresh data of a listing, e.g. live or delayed */
    SharedBars(HistoricalDataPort port, Function<String, TradingCalendar> calendars, Function<Listing, DataQuality> quality,
               Clock clock, String source) {
        this.port = port;
        this.calendars = calendars;
        this.quality = quality;
        this.clock = clock;
        this.source = source;
    }

    /** The current series: from the running stream when there is one, otherwise read once. */
    BarSeries current(Listing listing, HistoryRequest request) {
        synchronized (this) {
            Topic topic = topics.get(new Key(listing.id().value(), request));
            if (topic != null && topic.latest != null) return topic.latest;
        }
        TradingCalendar calendar = calendars.apply(listing.exchangeId());
        try {
            HistoricalDataSnapshot snapshot = port.load(listing, request);
            return new BarAssembler(listing, request.period(), calendar, source).accept(snapshot, clock.instant(), quality.apply(listing));
        } catch (RuntimeException failure) {
            return new BarSeries(listing, request.period(), calendar.zone(), List.of(), source, DataQuality.UNAVAILABLE, clock.instant(), false);
        }
    }

    synchronized Subscription follow(Listing listing, HistoryRequest request, Consumer<BarSeries> onSeries, Consumer<Throwable> onError) {
        Reader reader = new Reader(onSeries, onError == null ? ignored -> { } : onError);
        Key key = new Key(listing.id().value(), request);
        Topic topic = topics.computeIfAbsent(key, ignored -> new Topic(key, listing, request));
        topic.readers.add(reader);
        if (topic.stream == null) {
            open(topic);
        } else if (topic.latest != null) {
            deliver(reader, topic.latest);
        }
        return () -> leave(topic, reader);
    }

    synchronized void resume() {
        if (closed) return;
        for (Topic topic : List.copyOf(topics.values())) {
            if (topic.broken || topic.stream == null) open(topic);
        }
    }

    synchronized void interrupted() {
        for (Topic topic : topics.values()) broke(topic, null);
    }

    synchronized int streams() {
        return (int) topics.values().stream().filter(topic -> topic.stream != null && !topic.broken).count();
    }

    /** Call with the lock held. */
    private void open(Topic topic) {
        Subscription previous = topic.stream;
        topic.stream = null;
        if (previous != null) SharedQuotes.closeQuietly(previous);
        topic.broken = false;
        try {
            topic.stream = port.subscribe(topic.listing, topic.request, snapshot -> accept(topic, snapshot), failure -> broke(topic, failure));
        } catch (RuntimeException failure) {
            topic.broken = true;
            topic.latest = topic.assembler.current(clock.instant(), topic.latest == null ? DataQuality.UNAVAILABLE : DataQuality.STALE);
            for (Reader reader : List.copyOf(topic.readers)) {
                deliver(reader, topic.latest);
                try {
                    reader.onError().accept(failure);
                } catch (RuntimeException ignored) {
                    // A reader's own failure is not the feed's.
                }
            }
        }
    }

    private synchronized void accept(Topic topic, HistoricalDataSnapshot snapshot) {
        if (closed || topics.get(topic.key) != topic) return;
        topic.broken = false;
        topic.latest = topic.assembler.accept(snapshot, clock.instant(), quality.apply(topic.listing));
        for (Reader reader : List.copyOf(topic.readers)) deliver(reader, topic.latest);
    }

    private synchronized void broke(Topic topic, Throwable failure) {
        if (closed || topic.broken) return;
        topic.broken = true;
        topic.latest = topic.assembler.current(clock.instant(), topic.latest == null ? DataQuality.UNAVAILABLE : DataQuality.STALE);
        for (Reader reader : List.copyOf(topic.readers)) deliver(reader, topic.latest);
    }

    private void leave(Topic topic, Reader reader) {
        Subscription stream = null;
        synchronized (this) {
            topic.readers.remove(reader);
            if (topic.readers.isEmpty() && topics.get(topic.key) == topic) {
                topics.remove(topic.key);
                stream = topic.stream;
                topic.stream = null;
            }
        }
        if (stream != null) SharedQuotes.closeQuietly(stream);
    }

    private static void deliver(Reader reader, BarSeries value) {
        try {
            reader.onSeries().accept(value);
        } catch (RuntimeException ignored) {
            // One failing reader must not stop the others.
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
