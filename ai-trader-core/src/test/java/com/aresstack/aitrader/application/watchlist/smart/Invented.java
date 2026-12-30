package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Invented securities, lists and a depot for the tests of this package. */
final class Invented {
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** Wednesday evening in Berlin. */
    static final Instant NOW = Instant.parse("2026-12-16T17:30:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, BERLIN);

    private Invented() {
    }

    static String isin(String letter) {
        return "XX000000000" + letter;
    }

    static Listing listing(String letter, String venue) {
        return new Listing(new ListingId(letter + "." + venue), "id-" + letter, venue, venue, "USD", null);
    }

    static WatchlistEntry entry(String letter) {
        return entry(letter, "");
    }

    static WatchlistEntry entry(String letter, String group) {
        return new WatchlistEntry("Demo " + letter, listing(letter, "NNM"), group, isin(letter), "DEMO0" + letter);
    }

    static InstrumentRef ref(String letter) {
        return new InstrumentRef("id-" + letter, "", isin(letter), "");
    }

    static Watchlists lists(Watchlist... lists) {
        return new Watchlists(new WatchlistStore() {
            private List<Watchlist> stored = List.of(lists);

            @Override public List<Watchlist> load() {
                return stored;
            }

            @Override public void save(List<Watchlist> watchlists) {
                stored = watchlists;
            }
        });
    }

    static Watchlist list(String name, WatchlistEntry... entries) {
        return new Watchlist(name, name, List.of(entries));
    }

    static Watchlist index(String name, WatchlistEntry... entries) {
        return list(name, entries).withIndex(new IndexWatchlistLink("XX0000INDEX0", name, NOW, NOW));
    }

    static List<String> names(SmartList list) {
        return list.entries().stream().map(WatchlistEntry::instrumentName).toList();
    }

    /** What stands on the list, each group followed by its members. */
    static List<String> grouped(SmartList list) {
        List<String> all = new ArrayList<>();
        String group = "";
        for (WatchlistEntry entry : list.entries()) {
            if (!entry.group().equals(group)) all.add("[" + entry.group() + "]");
            group = entry.group();
            all.add(entry.instrumentName());
        }
        return all;
    }

    /** A depot that changes when the test says so. */
    static final class Depot implements Holdings {
        private final List<Runnable> listeners = new ArrayList<>();
        private List<Held> held = List.of();
        private String account;

        void open(String name, String... letters) {
            account = name;
            held = java.util.Arrays.stream(letters).map(letter -> new Held(ref(letter), new Holding(BigDecimal.TEN, Optional.empty()))).toList();
            List.copyOf(listeners).forEach(Runnable::run);
        }

        int listeners() {
            return listeners.size();
        }

        @Override public List<Held> all() {
            return held;
        }

        @Override public Optional<String> account() {
            return Optional.ofNullable(account);
        }

        @Override public Subscription onChange(Runnable listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
    }
}
