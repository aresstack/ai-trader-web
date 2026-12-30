package com.aresstack.aitrader.application.today.cards;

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

/** The securities the user holds or watches: what is in the depot and in the watchlists kept by hand. */
public final class OwnValues {
    /** So many are followed at the same time; more would only cost streams. */
    static final int MOST = 60;

    /**
     * @param listing the venue the user watches it at, or the usual one for a holding
     * @param held    it is in the depot
     */
    public record Own(Instrument instrument, Listing listing, boolean held) {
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
    }

    /** An index whose shares stand in while the user has no values of his own. */
    public record StandIn(String index, List<Own> shares) {
    }

    private final Supplier<List<Watchlist>> watchlists;
    private final DepotSource depot;
    private final TodayInstruments instruments;

    public OwnValues(Supplier<List<Watchlist>> watchlists, DepotSource depot, TodayInstruments instruments) {
        this.watchlists = Objects.requireNonNull(watchlists, "watchlists");
        this.depot = Objects.requireNonNull(depot, "depot");
        this.instruments = Objects.requireNonNull(instruments, "instruments");
    }

    public Values values() {
        Map<String, Own> own = new LinkedHashMap<>();
        boolean[] pending = {false};
        depot.read().ifPresent(held -> held.positions().forEach(position -> {
            if (position.instrumentId() == null || position.instrumentId().isBlank() || position.quantity() != null && position.quantity().signum() == 0) return;
            var found = instruments.byIds(List.of(position.instrumentId()));
            found.get().ifPresent(value -> own.put(key(value.instrument()), new Own(value.instrument(), value.listing(), true)));
            pending[0] |= found.pending();
        }));
        for (Watchlist list : watchlists.get()) {
            if (list.index().isPresent()) continue;
            for (WatchlistEntry entry : list.entries()) add(own, entry);
        }
        return new Values(own.values().stream().limit(MOST).toList(), pending[0]);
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

    private static void add(Map<String, Own> values, WatchlistEntry entry) {
        Instrument instrument = TodayInstruments.named(entry.listing(), entry.instrumentName(), entry.isin(), entry.wkn());
        values.putIfAbsent(key(instrument), new Own(instrument, entry.listing(), false));
    }

    /** The same security counts once, whichever venue it is watched at. */
    private static String key(Instrument instrument) {
        return instrument.isin() == null || instrument.isin().isBlank() ? instrument.id() : instrument.isin();
    }
}
