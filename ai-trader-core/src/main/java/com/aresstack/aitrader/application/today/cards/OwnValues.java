package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The securities the user holds or watches: what is in the depot, in the practice account and in the watchlists kept by
 * hand. Behind a warrant stands a share, and that share is the user's own value just as much.
 */
public final class OwnValues {
    /** So many are followed at the same time; more would only cost streams. */
    static final int MOST = 60;

    /**
     * @param listing   the venue the user watches it at, or the usual one for a holding; null when none is known
     * @param held      it is in the depot
     * @param practised it is in the practice account and not in the depot
     * @param behind    what a derivative follows; null for a share, and as long as it is not known
     */
    public record Own(Instrument instrument, Listing listing, boolean held, boolean practised, Underlyings.Behind behind) {
        /** The paper at its venue; null when none is known. */
        TodayInstruments.Found paper() {
            return listing == null ? null : new TodayInstruments.Found(instrument, listing);
        }

        /** The security that news and dates are about: the one behind a product, otherwise this one. */
        Own subject() {
            return behind == null || behind.instrument() == null ? this : new Own(behind.instrument(), behind.listing(), held, practised, null);
        }

        /** Every identifier the security is known by, for headlines and dates. */
        Set<String> keys() {
            Set<String> keys = new LinkedHashSet<>();
            for (String key : List.of(text(instrument.isin()), text(instrument.id()), text(instrument.wkn()), text(instrument.symbol()))) {
                if (!key.isEmpty()) keys.add(key);
            }
            return keys;
        }

        private static String text(String value) {
            return value == null ? "" : value.strip();
        }
    }

    /**
     * @param own     what the user holds or watches, holdings first; each security once
     * @param pending a holding is still being looked up
     */
    public record Values(List<Own> own, boolean pending) {
        /** What news and dates can be about, each security once, holdings first. */
        List<Own> subjects() {
            Map<String, Own> all = new LinkedHashMap<>();
            for (Own value : own) all.putIfAbsent(key(value.subject().instrument()), value.subject());
            return List.copyOf(all.values());
        }

        /** Every identifier one of these securities is known by. */
        Set<String> keys() {
            Set<String> keys = new LinkedHashSet<>();
            subjects().forEach(value -> keys.addAll(value.keys()));
            return keys;
        }
    }

    /** An index whose shares stand in while the user has no values of his own. */
    public record StandIn(String index, List<Own> shares) {
    }

    private final Supplier<List<Watchlist>> watchlists;
    private final DepotSource depot;
    private final DepotSource practice;
    private final TodayInstruments instruments;
    private final Underlyings underlyings;

    public OwnValues(Supplier<List<Watchlist>> watchlists, DepotSource depot, DepotSource practice, TodayInstruments instruments, Underlyings underlyings) {
        this.watchlists = Objects.requireNonNull(watchlists, "watchlists");
        this.depot = Objects.requireNonNull(depot, "depot");
        this.practice = Objects.requireNonNull(practice, "practice");
        this.instruments = Objects.requireNonNull(instruments, "instruments");
        this.underlyings = Objects.requireNonNull(underlyings, "underlyings");
    }

    public Values values() {
        Map<String, Own> own = new LinkedHashMap<>();
        boolean pending = add(own, depot, true);
        pending |= add(own, practice, false);
        for (Watchlist list : watchlists.get()) {
            if (list.index().isPresent()) continue;
            for (WatchlistEntry entry : list.entries()) add(own, entry);
        }
        return new Values(own.values().stream().limit(MOST).toList(), pending);
    }

    /** @return whether one of the holdings is still being looked up */
    private boolean add(Map<String, Own> own, DepotSource source, boolean held) {
        DepotSource.Depot depot = source.read().orElse(null);
        if (depot == null) return false;
        boolean pending = false;
        for (AccountPosition position : depot.positions()) {
            String id = position.instrumentId();
            if (id == null || id.isBlank() || position.quantity() != null && position.quantity().signum() == 0) continue;
            Optional<TodayInstruments.Found> found = depot.known(id);
            if (found.isEmpty()) {
                var looked = instruments.byIds(List.of(id));
                found = looked.get();
                pending |= looked.pending();
            }
            found.ifPresent(value -> own.computeIfAbsent(key(value.instrument()), ignored -> own(value.instrument(), value.listing(), held, !held)));
        }
        return pending;
    }

    /** The first watchlist that mirrors an index. */
    public Optional<StandIn> standIn() {
        for (Watchlist list : watchlists.get()) {
            if (list.index().isEmpty() || list.entries().isEmpty()) continue;
            Map<String, Own> shares = new LinkedHashMap<>();
            for (WatchlistEntry entry : list.entries()) add(shares, entry);
            return Optional.of(new StandIn(list.index().get().indexName(), new ArrayList<>(shares.values()).subList(0, Math.min(MOST, shares.size()))));
        }
        return Optional.empty();
    }

    private void add(Map<String, Own> values, WatchlistEntry entry) {
        Instrument instrument = TodayInstruments.named(entry.listing(), entry.instrumentName(), entry.isin(), entry.wkn());
        if (!values.containsKey(key(instrument))) values.put(key(instrument), own(instrument, entry.listing(), false, false));
    }

    private Own own(Instrument instrument, Listing listing, boolean held, boolean practised) {
        return new Own(instrument, listing, held, practised, underlyings.of(instrument).orElse(null));
    }

    /** The same security counts once, whichever venue it is watched at. */
    private static String key(Instrument instrument) {
        return instrument.isin() == null || instrument.isin().isBlank() ? instrument.id() : instrument.isin();
    }
}
