package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.position.RelatedPositions.Held;
import com.aresstack.aitrader.application.trading.position.RelatedPositions.Relation;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Follows what the user holds around one security; see {@link PositionWatch#follow(Instrument, Consumer)}. */
final class RelatedWatch implements Subscription {
    private static final System.Logger LOG = System.getLogger(RelatedWatch.class.getName());

    /** Where the positions lie: the depot of the bank and the practice accounts. */
    record Sources(List<PositionSource> bank, List<PositionSource> practice) {
        List<PositionSource> all() {
            List<PositionSource> all = new ArrayList<>(bank);
            all.addAll(practice);
            return all;
        }
    }

    private final Sources sources;
    private final TradingData data;
    private final ProductLinks links;
    private final Executor worker;
    private final Duration pace;
    private final Instrument security;
    private final Consumer<RelatedPositions> listener;
    private final AtomicBoolean waiting = new AtomicBoolean();
    private final List<Subscription> changes = new ArrayList<>();
    /** The prices of what lies in the depot of the bank, by venue; the practice accounts follow theirs themselves. */
    private final Map<Listing, Subscription> prices = new HashMap<>();
    private RelatedPositions told;
    private boolean busy, again;
    private volatile boolean closed;

    RelatedWatch(Sources sources, TradingData data, ProductLinks links, Executor worker, Duration pace, Instrument security, Consumer<RelatedPositions> listener) {
        this.sources = sources;
        this.data = data;
        this.links = links;
        this.worker = worker;
        this.pace = pace;
        this.security = security;
        this.listener = listener;
    }

    RelatedWatch start() {
        execute(() -> {
            connect();
            look();
        });
        return this;
    }

    private synchronized void connect() {
        if (closed) return;
        sources.all().forEach(source -> changes.add(source.onChange(this::due)));
        changes.add(links.onChange(link -> due()));
    }

    /** Something has changed: looks soon, but not more often than anybody can read. */
    private void due() {
        if (closed || !waiting.compareAndSet(false, true)) return;
        Runnable work = () -> {
            waiting.set(false);
            look();
        };
        if (pace.isZero()) execute(work);
        else CompletableFuture.delayedExecutor(pace.toMillis(), TimeUnit.MILLISECONDS, this::execute).execute(work);
    }

    /** One round at a time. What changes during it, as a price that is told while it is only beginning to be followed, is looked at in another one. */
    private void look() {
        synchronized (this) {
            again = true;
            if (busy) return;
            busy = true;
        }
        while (another()) round();
    }

    private synchronized boolean another() {
        busy = again && !closed;
        again = false;
        return busy;
    }

    private void round() {
        RelatedPositions now;
        try {
            now = read();
            follow(now.held());
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Was zu einem Wertpapier gehalten wird, ließ sich nicht lesen.", failure);
            // Whoever waits for the first answer is not left waiting; later ones keep what was known.
            now = told != null ? told : new RelatedPositions(ProductLink.itself(security), List.of(), false);
        }
        if (closed || now.equals(told)) return;
        told = now;
        listener.accept(now);
    }

    private RelatedPositions read() {
        boolean depot = sources.bank().stream().allMatch(PositionSource::known);
        ProductLink about = links.find(security);
        List<Held> held = new ArrayList<>();
        for (PositionSource source : sources.all()) {
            for (OwnPosition position : source.read(reference -> RelatedPositions.relation(about, reference, links.find(reference)) != null)) {
                ProductLink link = links.find(position.instrument());
                Relation relation = RelatedPositions.relation(about, InstrumentRef.of(position.instrument()), link);
                if (relation != null) held.add(new Held(position, link, relation));
            }
        }
        return new RelatedPositions(about, held, depot);
    }

    private synchronized void follow(List<Held> held) {
        if (closed) return;
        List<Listing> wanted = held.stream().map(Held::position).filter(position -> !position.practising() && position.listing() != null).map(OwnPosition::listing).distinct().toList();
        prices.entrySet().removeIf(price -> {
            if (wanted.contains(price.getKey())) return false;
            price.getValue().close();
            return true;
        });
        for (Listing listing : wanted) {
            if (!prices.containsKey(listing)) prices.put(listing, data.followQuote(listing, quote -> due(), failure -> { }));
        }
    }

    private void execute(Runnable work) {
        try {
            worker.execute(work);
        } catch (RuntimeException closing) {
            // The program ends.
            waiting.set(false);
        }
    }

    /** Never waits for a look that is under way. */
    @Override public void close() {
        if (closed) return;
        closed = true;
        execute(this::disconnect);
    }

    private synchronized void disconnect() {
        changes.forEach(Subscription::close);
        changes.clear();
        prices.values().forEach(Subscription::close);
        prices.clear();
    }
}
