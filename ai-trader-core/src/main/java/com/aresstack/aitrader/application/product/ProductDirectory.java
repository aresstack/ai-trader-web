package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductKinds;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Keeps every link, finds out the missing ones in the background and remembers them between two runs. One lookup
 * runs at a time, because a product page is read with an invisible browser: what the user looks at comes first, then
 * the rest in the order it was asked for. Without a connection the questions wait.
 *
 * <p>Thread-safe. Listeners are called on the thread that brought the answer and must hand over quickly.
 */
public final class ProductDirectory implements ProductLinks, AutoCloseable {
    /** Where the links are kept between two runs. */
    public interface Store {
        List<ProductLink> load();

        void save(List<ProductLink> links);
    }

    private static final System.Logger LOG = System.getLogger(ProductDirectory.class.getName());
    /** How long an unanswered question rests before it is asked again; the last pause repeats. */
    private static final List<Duration> PAUSES = List.of(Duration.ofMinutes(2), Duration.ofMinutes(10), Duration.ofHours(1), Duration.ofHours(6));
    /** The issuer sets strike and barrier of a product without end anew every day. */
    private static final Duration MOVING_TERMS = Duration.ofHours(18);
    /** All other terms only change when the company splits its shares, merges or pays a special dividend. */
    private static final Duration FIXED_TERMS = Duration.ofDays(7);

    private static final class Entry {
        private ProductLink link;
        /** Somebody asked for it since the program started; everything else rests on the disk. */
        private boolean wanted;
        /** In the queue or being looked up. */
        private boolean waiting;
        private int failures;
        private Instant restsUntil = Instant.MIN;

        private Entry(ProductLink link) {
            this.link = link;
        }
    }

    private final UnaryOperator<ProductLink> lookup;
    private final Store store;
    private final Executor worker;
    private final Clock clock;
    private final BooleanSupplier connected;
    private final List<Consumer<ProductLink>> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Deque<Entry> queue = new ArrayDeque<>();
    /** One writes at a time. Whoever holds it may take the lock of this object, never the other way round. */
    private final Object disk = new Object();
    private boolean working;
    private boolean saving;
    private boolean closed;

    /**
     * @param lookup    finds out more about a link, see {@link ProductLookup#look}; may block and fail
     * @param worker    runs the lookups and the saving
     * @param connected whether a lookup can succeed now; call {@link #refresh} when that changes
     */
    public ProductDirectory(UnaryOperator<ProductLink> lookup, Store store, Executor worker, Clock clock, BooleanSupplier connected) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.store = Objects.requireNonNull(store, "store");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.connected = Objects.requireNonNull(connected, "connected");
        for (ProductLink link : store.load()) register(new Entry(link));
    }

    @Override public ProductLink find(Instrument instrument) {
        return ask(instrument, false);
    }

    @Override public ProductLink focus(Instrument instrument) {
        return ask(instrument, true);
    }

    private ProductLink ask(Instrument instrument, boolean first) {
        Entry entry;
        synchronized (this) {
            entry = entry(instrument);
            // Its category answers for most shares; they need no entry.
            if ((entry == null || !entry.link.known()) && ProductKinds.itself(instrument)) return ProductLink.itself(instrument);
            if (entry == null) entry = register(new Entry(ProductLink.searching(instrument)));
            else if (entry.link.instrument().type().isBlank() && !instrument.type().isBlank()) entry.link = entry.link.with(instrument);
            entry.wanted = true;
            queue(entry, first);
        }
        work();
        synchronized (this) {
            return entry.link;
        }
    }

    @Override public ProductLink await(Instrument instrument, Duration patience) {
        long deadline = System.nanoTime() + patience.toNanos();
        ProductLink link = focus(instrument);
        synchronized (this) {
            while (link.state() == ProductLink.State.SEARCHING && !closed) {
                long left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (left <= 0) break;
                try {
                    wait(left);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    break;
                }
                link = entry(instrument).link;
            }
        }
        return link;
    }

    @Override public synchronized List<ProductLink> on(Instrument underlying) {
        Set<ProductLink> found = new LinkedHashSet<>();
        for (Entry entry : entries.values()) {
            if (entry.link.known() && same(entry.link.subject(), underlying)) found.add(entry.link);
        }
        return List.copyOf(found);
    }

    @Override public Subscription onChange(Consumer<ProductLink> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) {
        // What was looked up or chosen before knows more than a row of a search.
        settle(product, link -> {
            if (link.known()) return link;
            ProductLink known = link.to(underlying, Optional.empty());
            return terms == null || known.terms().isPresent() ? known : known.withTerms(terms, Optional.empty(), null);
        });
    }

    @Override public void choose(Instrument product, Instrument underlying) {
        settle(product, link -> link.decided(underlying));
    }

    private void settle(Instrument product, UnaryOperator<ProductLink> change) {
        ProductLink before;
        ProductLink after;
        synchronized (this) {
            Entry entry = entry(product);
            if (entry == null) entry = register(new Entry(ProductLink.searching(product)));
            before = entry.link;
            after = change.apply(before);
            entry.link = after;
            entry.wanted = true;
            entry.restsUntil = Instant.MIN;
            queue(entry, true);
        }
        if (!after.equals(before)) changed(after);
        work();
    }

    /** Asks again whatever somebody wanted to know and is due. Call it when the connection is back and every few minutes. */
    public void refresh() {
        synchronized (this) {
            for (Entry entry : entries.values()) if (entry.wanted) queue(entry, false);
        }
        work();
    }

    /** Lets an entry wait for its lookup if there is anything to find out about it now. Call it while holding the lock. */
    private void queue(Entry entry, boolean first) {
        if (entry.waiting) {
            // An entry that has left the queue is being looked up already.
            if (first && queue.remove(entry)) queue.addFirst(entry);
            return;
        }
        if (!incomplete(entry.link) || clock.instant().isBefore(entry.restsUntil)) return;
        entry.waiting = true;
        if (first) queue.addFirst(entry);
        else queue.addLast(entry);
    }

    private boolean incomplete(ProductLink link) {
        if (link.state() == ProductLink.State.ITSELF || link.ended(LocalDate.now(clock))) return false;
        if (link.state() == ProductLink.State.SEARCHING || link.state() == ProductLink.State.UNKNOWN || link.asOf().isEmpty()) return true;
        boolean moving = link.endless() || link.known() && (link.listing().isEmpty() || nameless(link.subject()));
        return link.asOf().get().plus(moving ? MOVING_TERMS : FIXED_TERMS).isBefore(clock.instant());
    }

    /** Ratings, company figures and the reports of insiders are found by the ISIN of a share. */
    private static boolean nameless(Instrument subject) {
        return subject.isin().isBlank() && !subject.isIndex();
    }

    private void work() {
        synchronized (this) {
            if (working || closed || queue.isEmpty() || !connected.getAsBoolean()) return;
            working = true;
        }
        try {
            worker.execute(() -> {
                for (Entry entry = next(); entry != null; entry = next()) look(entry);
            });
        } catch (RejectedExecutionException ending) {
            synchronized (this) {
                working = false;
            }
        }
    }

    private synchronized Entry next() {
        Entry entry = closed || !connected.getAsBoolean() ? null : queue.pollFirst();
        working = entry != null;
        return entry;
    }

    private void look(Entry entry) {
        ProductLink asked;
        synchronized (this) {
            asked = entry.link;
        }
        ProductLink found = asked;
        RuntimeException failure = null;
        long begun = System.nanoTime();
        try {
            found = lookup.apply(asked);
        } catch (RuntimeException broken) {
            failure = broken;
        }
        Duration took = Duration.ofNanos(System.nanoTime() - begun);
        ProductLink before;
        ProductLink after;
        Duration pause;
        synchronized (this) {
            before = entry.link;
            after = joined(before, found);
            entry.link = after;
            entry.waiting = false;
            entry.failures = incomplete(after) ? entry.failures + 1 : 0;
            pause = entry.failures == 0 ? null : PAUSES.get(Math.min(entry.failures, PAUSES.size()) - 1);
            entry.restsUntil = pause == null ? Instant.MIN : clock.instant().plus(pause);
            register(entry);
            notifyAll();
        }
        ProductLog.lookedUp(after, failure, took, pause);
        if (!after.equals(before)) changed(after);
    }

    /** An underlying that was named while the lookup was running stays, and a lookup that failed takes nothing away. */
    private static ProductLink joined(ProductLink now, ProductLink found) {
        if (now.known()) return found.known() && found.chosen() == now.chosen() && same(found.subject(), now.subject()) ? found : now;
        if (found.state() == ProductLink.State.SEARCHING) return now.unanswered();
        return now.state() == ProductLink.State.AMBIGUOUS && found.state() == ProductLink.State.UNKNOWN ? now : found;
    }

    private void changed(ProductLink link) {
        for (Consumer<ProductLink> listener : listeners) {
            try {
                listener.accept(link);
            } catch (RuntimeException failure) {
                // One window that stumbles over the change must not keep it from the others.
                LOG.log(System.Logger.Level.WARNING, "Basiswert nicht übernommen", failure);
            }
        }
        synchronized (this) {
            if (saving || closed) return;
            saving = true;
        }
        try {
            worker.execute(this::save);
        } catch (RejectedExecutionException ending) {
            // Closing saves.
        }
    }

    /** Takes the links only when it is its turn to write, so an older list never replaces a newer one. */
    private void save() {
        synchronized (disk) {
            List<ProductLink> links;
            synchronized (this) {
                saving = false;
                links = kept();
            }
            try {
                store.save(links);
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Basiswerte nicht gespeichert", failure);
            }
        }
    }

    /** Only answers are worth keeping; a security without a category was merely taken for a share. */
    private List<ProductLink> kept() {
        Set<ProductLink> links = new LinkedHashSet<>();
        for (Entry entry : entries.values()) {
            boolean answered = switch (entry.link.state()) {
                case KNOWN, AMBIGUOUS -> true;
                case ITSELF -> ProductKinds.itself(entry.link.instrument());
                case SEARCHING, UNKNOWN -> false;
            };
            if (answered) links.add(entry.link);
        }
        return List.copyOf(links);
    }

    private Entry entry(Instrument instrument) {
        return keys(instrument).stream().map(entries::get).filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** Makes an entry answer for every name of its security. Asked for by WKN here and by id there, two entries become one. */
    private Entry register(Entry entry) {
        Set<String> keys = keys(entry.link.instrument());
        Entry other = keys.stream().map(entries::get).filter(found -> found != null && found != entry).findFirst().orElse(null);
        Entry stays = other != null && (other.link.chosen() || !entry.link.known()) ? other : entry;
        if (other != null) entries.replaceAll((key, named) -> named == entry || named == other ? stays : named);
        keys.forEach(key -> entries.put(key, stays));
        return stays;
    }

    private static boolean same(Instrument one, Instrument two) {
        return !Collections.disjoint(keys(one), keys(two));
    }

    /** The names of a security: its ISIN, the broker's id, which is the ISIN again for most of them, and the WKN. */
    private static Set<String> keys(Instrument instrument) {
        Set<String> keys = new LinkedHashSet<>();
        for (String key : new String[] {instrument.isin(), instrument.id(), instrument.wkn()}) {
            if (key != null && !key.isBlank()) keys.add(key.strip().toUpperCase(Locale.ROOT));
        }
        return keys;
    }

    @Override public void close() {
        synchronized (this) {
            closed = true;
            queue.clear();
            notifyAll();
            if (!saving) return;
        }
        save();
    }
}
