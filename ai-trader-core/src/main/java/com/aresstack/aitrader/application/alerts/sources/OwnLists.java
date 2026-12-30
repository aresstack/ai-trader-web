package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.alerts.AlertLists;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionSource;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The lists of the user an alarm can be for as a whole: what lies in their depots, the shares that move the products there,
 * and their watchlists. The depot is that of the bank and their own practice accounts together, whichever of them the
 * windows show, or an alarm would come and go with that choice.
 *
 * <p>What takes a while is read in the background and kept, so every answer comes at once. As long as something is not
 * known, nothing counts as gone: before the login an alarm on the depot keeps what it watched yesterday.
 */
public final class OwnLists implements AlertLists, AutoCloseable {
    /** What the lists that are no watchlists are found by. */
    public static final String DEPOT = "depot", UNDERLYINGS = "underlyings";
    private static final System.Logger LOG = System.getLogger(OwnLists.class.getName());
    /** So long nobody is asked again for a name the bank did not tell. */
    private static final Duration ASKED = Duration.ofMinutes(1);

    /**
     * What is known about a list; two of them are equal as long as nothing has changed.
     *
     * @param held the ids of what is on it, or null while nobody can say
     */
    private record Found(String id, String name, List<Member> members, Set<String> held, String nothing) {
        Listed listed() {
            return new Listed(id, name, members, security -> held == null || held.contains(security.id()), nothing);
        }
    }

    /** Everything that was read, and what of it is offered: the underlyings only to whoever holds a product. */
    private record Known(List<Found> found, Map<String, Listed> all, List<Listed> offered) {
        static Known of(List<Found> found, boolean products) {
            Map<String, Listed> all = new LinkedHashMap<>();
            found.forEach(one -> all.put(one.id(), one.listed()));
            return new Known(found, all, all.values().stream().filter(list -> products || !list.id().equals(UNDERLYINGS)).toList());
        }

        boolean same(Known other) {
            return other != null && found.equals(other.found) && offered.size() == other.offered.size();
        }
    }

    private final Watchlists watchlists;
    private final Holdings bank;
    private final Function<InstrumentRef, Optional<Instrument>> names;
    private final List<PositionSource> practice;
    private final Supplier<ProductLinks> links;
    private final Executor worker;
    private final Duration pace;

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final List<Subscription> following = new CopyOnWriteArrayList<>();
    private final AtomicBoolean waiting = new AtomicBoolean();
    /** Held while the lists are read, one round at a time; never while somebody is told. */
    private final Object reading = new Object();
    private final Map<String, Instrument> named = new HashMap<>();
    private final Map<String, Long> asked = new HashMap<>();
    private final Map<Watchlist, Found> converted = new IdentityHashMap<>();
    private ProductLinks linked;
    private volatile Known known;
    private volatile boolean closed;

    /**
     * @param bank     the depot at the bank
     * @param names    asks the bank who a security is; may block
     * @param practice the user's own practice accounts; may be none
     * @param links    knows what moves a product
     * @param pace     pause between a change and the look at it, so that a price in the depot does not cause one each time
     */
    public OwnLists(Watchlists watchlists, Holdings bank, Function<InstrumentRef, Optional<Instrument>> names, List<PositionSource> practice,
                    Supplier<ProductLinks> links, Executor worker, Duration pace) {
        this.watchlists = Objects.requireNonNull(watchlists, "watchlists");
        this.bank = Objects.requireNonNull(bank, "bank");
        this.names = Objects.requireNonNull(names, "names");
        this.practice = List.copyOf(practice);
        this.links = Objects.requireNonNull(links, "links");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.pace = Objects.requireNonNull(pace, "pace");
    }

    /** Begins to read and to follow what changes. */
    public OwnLists start() {
        following.add(watchlists.observe(lists -> due(pace)));
        following.add(bank.onChange(() -> due(pace)));
        practice.forEach(account -> following.add(account.onChange(() -> due(pace))));
        due(Duration.ZERO);
        return this;
    }

    // ── Answers ────────────────────────────────────────────────

    @Override public List<Listed> all() {
        Known now = known;
        return now == null ? List.of() : now.offered();
    }

    @Override public Optional<Listed> find(String id) {
        Known now = known;
        // Nobody has looked yet: whatever the list held it holds still.
        return now == null ? Optional.of(new Listed(id, "", List.of(), security -> true, "Listen werden gelesen")) : Optional.ofNullable(now.all().get(id));
    }

    @Override public Subscription onChange(Runnable changed) {
        listeners.add(changed);
        return () -> listeners.remove(changed);
    }

    // ── Reading ────────────────────────────────────────────────

    /** Something may have changed: looks soon, once for everything that comes until then. */
    private void due(Duration pause) {
        if (closed || !waiting.compareAndSet(false, true)) return;
        Runnable look = () -> {
            waiting.set(false);
            look();
        };
        try {
            (pause.isZero() ? worker : CompletableFuture.delayedExecutor(pause.toMillis(), TimeUnit.MILLISECONDS, worker)).execute(look);
        } catch (RejectedExecutionException ending) {
            waiting.set(false);
        }
    }

    private void look() {
        boolean changed;
        synchronized (reading) {
            if (closed) return;
            try {
                Known next = read();
                changed = !next.same(known);
                if (changed) known = next;
            } catch (RuntimeException failure) {
                // What was known goes on counting.
                LOG.log(System.Logger.Level.WARNING, "Die Listen für die Alarme sind nicht lesbar.", failure);
                return;
            }
        }
        if (changed) listeners.forEach(Runnable::run);
    }

    private Known read() {
        ProductLinks products = links.get();
        if (products != linked) {
            linked = products;
            following.add(products.onChange(link -> due(pace)));
        }
        // Asked before and after: a depot that is taken away in between looks like an empty one.
        boolean sure = known();
        Map<String, Member> held = new LinkedHashMap<>();
        Set<String> ids = new HashSet<>();
        for (Holdings.Held position : bank.all()) {
            ids.add(position.security().instrumentId());
            name(position.security()).ifPresent(security -> held.putIfAbsent(security.id(), new Member(security, null)));
        }
        for (PositionSource account : practice) {
            for (OwnPosition position : account.read()) held.putIfAbsent(position.instrument().id(), new Member(position.instrument(), position.listing()));
        }
        ids.addAll(held.keySet());
        sure &= known();

        List<Member> depot = List.copyOf(held.values());
        String nothing = bank.account().isEmpty() ? "Depot erst nach der Anmeldung" : ids.isEmpty() ? "Depot ist leer" : "Depot wird gelesen";
        List<Found> found = new ArrayList<>();
        found.add(new Found(DEPOT, "Mein Depot", depot, sure ? Set.copyOf(ids) : null, nothing));
        found.add(underlyings(depot, products, sure, nothing));
        List<Watchlist> lists = watchlists.all();
        converted.keySet().retainAll(lists);
        for (Watchlist list : lists) found.add(converted.computeIfAbsent(list, OwnLists::found));
        return Known.of(List.copyOf(found), depot.stream().anyMatch(member -> products.find(member.instrument()).product()));
    }

    private boolean known() {
        return bank.account().isPresent() && practice.stream().allMatch(PositionSource::known);
    }

    /**
     * What moves the products in the depot, and the shares that lie there themselves. The venue is the one the user prefers,
     * not that of strike and barrier: a share that falls in Germany in the morning must not wait for New York.
     */
    private static Found underlyings(List<Member> depot, ProductLinks links, boolean sure, String nothing) {
        Map<String, Member> moving = new LinkedHashMap<>();
        boolean searching = false, unknown = false;
        for (Member member : depot) {
            ProductLink link = links.find(member.instrument());
            if (link.known()) moving.putIfAbsent(link.subject().id(), new Member(link.subject(), null));
            else if (!link.product()) moving.putIfAbsent(member.instrument().id(), member);
            else if (link.state() == ProductLink.State.SEARCHING) searching = true;
            else unknown = true;
        }
        return new Found(UNDERLYINGS, "Meine Basiswerte", List.copyOf(moving.values()), sure && !searching ? Set.copyOf(moving.keySet()) : null,
                searching ? "Basiswerte werden gesucht" : unknown ? "Basiswert ist nicht bekannt" : nothing);
    }

    private static Found found(Watchlist list) {
        List<Member> members = list.entries().stream().map(entry -> new Member(security(entry), entry.listing())).toList();
        return new Found(list.id(), list.name(), members, members.stream().map(member -> member.instrument().id()).collect(Collectors.toSet()), "");
    }

    private static Instrument security(WatchlistEntry entry) {
        Listing listing = entry.listing();
        return new Instrument(listing.instrumentId(), entry.instrumentName(), listing.venue(), listing.currency(), entry.isin(), entry.wkn(), listing.priceFactor(),
                List.of(listing.exchangeId()));
    }

    /** The bank's depot names no more than numbers; who that is it says once, and an alarm without a name would help nobody. */
    private Optional<Instrument> name(InstrumentRef security) {
        String id = security.instrumentId();
        Instrument there = named.get(id);
        if (there != null) return Optional.of(there);
        Long before = asked.get(id);
        if (before != null && System.nanoTime() - before < ASKED.toNanos()) return Optional.empty();
        Optional<Instrument> told = names.apply(security).filter(one -> !one.name().isBlank());
        if (told.isPresent()) {
            named.put(id, told.get());
            asked.remove(id);
        } else {
            asked.put(id, System.nanoTime());
            CompletableFuture.delayedExecutor(ASKED.toMillis(), TimeUnit.MILLISECONDS, worker).execute(() -> due(Duration.ZERO));
        }
        return told;
    }

    @Override public void close() {
        closed = true;
        following.forEach(Subscription::close);
    }
}
