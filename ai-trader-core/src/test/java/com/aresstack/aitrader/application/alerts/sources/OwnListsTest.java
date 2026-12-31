package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.alerts.AlertLists.Listed;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionSource;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnListsTest {
    private static final Instrument SHARE = instrument("demo-a", "Demo Industrie AG"), OTHER = instrument("demo-b", "Demo Handel AG"),
            INDEX = instrument("demo-i", "Demo Index"),
            WARRANT = new Instrument("demo-w", "Demo Call", "Demo", "EUR", "", "", BigDecimal.ONE, List.of("DEMO"), "", "Optionsschein");

    private final Bank bank = new Bank();
    private final Practice practice = new Practice();
    private final Links links = new Links();
    private final List<Instrument> known = new ArrayList<>(List.of(SHARE, OTHER, WARRANT, INDEX));
    private final List<String> asked = new ArrayList<>();
    private final List<Runnable> work = new ArrayList<>();
    private final Watchlists watchlists = new Watchlists(new WatchlistStore() {
        private List<Watchlist> stored = List.of(new Watchlist("list-1", "Meine Werte", List.of(entry(SHARE), entry(OTHER))));

        @Override public List<Watchlist> load() {
            return stored;
        }

        @Override public void save(List<Watchlist> lists) {
            stored = lists;
        }
    });
    private int told;
    private final OwnLists lists = new OwnLists(watchlists, bank, reference -> {
        asked.add(reference.instrumentId());
        return known.stream().filter(one -> one.id().equals(reference.instrumentId())).findFirst();
    }, List.of(practice), () -> links, work::add, Duration.ZERO);

    private static Instrument instrument(String id, String name) {
        return new Instrument(id, name, "Demo", "EUR", "", "", BigDecimal.ONE, List.of("DEMO"));
    }

    private static Listing venue(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + ".DEMO"), instrument.id(), "DEMO", "Demo", "EUR", BigDecimal.ONE);
    }

    private static WatchlistEntry entry(Instrument instrument) {
        return new WatchlistEntry(instrument.name(), venue(instrument));
    }

    private OwnLists start() {
        lists.onChange(() -> told++);
        lists.start();
        done();
        return lists;
    }

    /** Lets the worker do what is waiting. */
    private void done() {
        while (!work.isEmpty()) work.removeFirst().run();
    }

    private static List<String> names(Listed list) {
        return list.members().stream().map(member -> member.instrument().name()).toList();
    }

    private Listed depot() {
        return lists.find(OwnLists.DEPOT).orElseThrow();
    }

    @Test void beforeAnythingIsReadNothingCountsAsGone() {
        lists.start();

        Listed list = lists.find("list-1").orElseThrow();
        assertTrue(lists.all().isEmpty(), "there is nothing to offer yet");
        assertTrue(list.holds().test(SHARE));
        assertEquals("Listen werden gelesen", list.nothing());

        done();
        assertEquals("Meine Werte", lists.find("list-1").orElseThrow().name());
        assertTrue(lists.find("deleted").isEmpty(), "now a list that is not there is really gone");
    }

    @Test void watchlistsComeWithTheirVenuesAndFollowEveryChange() {
        start();

        Listed list = lists.find("list-1").orElseThrow();
        assertEquals(List.of("Demo Industrie AG", "Demo Handel AG"), names(list));
        assertEquals(venue(SHARE), list.members().getFirst().listing());
        assertFalse(list.holds().test(INDEX));

        watchlists.add("list-1", entry(INDEX));
        done();
        assertEquals(3, lists.find("list-1").orElseThrow().size());
        assertEquals(2, told);

        watchlists.remove("list-1", venue(SHARE).id());
        done();
        assertFalse(lists.find("list-1").orElseThrow().holds().test(SHARE));
    }

    @Test void beforeTheLoginTheDepotKeepsWhatItHeld() {
        start();

        assertEquals("Depot erst nach der Anmeldung", depot().nothing());
        assertTrue(depot().holds().test(SHARE), "nobody can say that it is not there any more");

        bank.open(SHARE);
        done();
        assertEquals(List.of("Demo Industrie AG"), names(depot()));
        assertFalse(depot().holds().test(OTHER));

        bank.open();
        done();
        assertEquals("Depot ist leer", depot().nothing());
        assertFalse(depot().holds().test(SHARE));
    }

    @Test void thePracticeAccountsBelongToTheDepot() {
        practice.hold(OTHER);
        bank.open(SHARE);
        start();

        assertEquals(List.of("Demo Industrie AG", "Demo Handel AG"), names(depot()));
        assertEquals(venue(OTHER), depot().members().get(1).listing());
        assertTrue(depot().holds().test(OTHER));
    }

    @Test void theBankIsAskedForANameOnlyOnce() {
        bank.open(SHARE);
        start();
        bank.open(SHARE, OTHER);
        done();
        bank.open(SHARE, OTHER);
        done();

        assertEquals(List.of("demo-a", "demo-b"), asked);
        assertEquals(2, told, "the third time nothing was new");
    }

    /** A card "demo-x fällt heute um 5 %" would help nobody. */
    @Test void whatHasNoNameYetIsHeldButNotWatched() {
        known.remove(OTHER);
        bank.open(OTHER);
        start();

        assertTrue(depot().members().isEmpty());
        assertEquals("Depot wird gelesen", depot().nothing());
        assertTrue(depot().holds().test(OTHER), "an alarm on it that is there stays");
    }

    @Test void theSharesBehindTheProductsAreAListOfTheirOwn() {
        links.put(WARRANT, ProductLink.searching(WARRANT).to(INDEX, Optional.of(venue(INDEX))));
        bank.open(SHARE);
        start();
        assertEquals(List.of("Mein Depot", "Meine Werte"), lists.all().stream().map(Listed::name).toList(), "without a product it would say the same as the depot");

        bank.open(SHARE, WARRANT);
        done();
        assertEquals(List.of("Mein Depot", "Meine Basiswerte", "Meine Werte"), lists.all().stream().map(Listed::name).toList());
        Listed moving = lists.find(OwnLists.UNDERLYINGS).orElseThrow();
        assertEquals(List.of("Demo Industrie AG", "Demo Index"), names(moving));
        assertEquals(null, moving.members().get(1).listing(), "the venue the user prefers counts, not that of the strike");

        // The warrant is sold: the list is offered no more, but an alarm on it finds it.
        bank.open(SHARE);
        done();
        assertEquals(2, lists.all().size());
        assertFalse(lists.find(OwnLists.UNDERLYINGS).orElseThrow().holds().test(INDEX));
    }

    @Test void whileAnUnderlyingIsLookedForNoneCountsAsGone() {
        links.put(WARRANT, ProductLink.searching(WARRANT));
        bank.open(WARRANT);
        start();

        Listed moving = lists.find(OwnLists.UNDERLYINGS).orElseThrow();
        assertEquals("Basiswerte werden gesucht", moving.nothing());
        assertTrue(moving.holds().test(INDEX));

        links.put(WARRANT, ProductLink.searching(WARRANT).to(INDEX, Optional.empty()));
        done();
        assertEquals(List.of("Demo Index"), names(lists.find(OwnLists.UNDERLYINGS).orElseThrow()));
    }

    @Test void afterClosingNothingIsFollowed() {
        start();
        lists.close();
        bank.open(SHARE);
        watchlists.create("Neue Liste");
        done();

        assertTrue(bank.listeners.isEmpty());
        assertTrue(practice.listeners.isEmpty());
        assertEquals(1, told);
    }

    private static final class Bank implements Holdings {
        final List<Runnable> listeners = new ArrayList<>();
        private List<Held> held = List.of();
        private boolean open;

        void open(Instrument... securities) {
            open = true;
            held = List.of(securities).stream().map(one -> new Held(new InstrumentRef(one.id(), "", "", ""), new Holding(BigDecimal.TEN, Optional.empty()))).toList();
            List.copyOf(listeners).forEach(Runnable::run);
        }

        @Override public List<Held> all() {
            return held;
        }

        @Override public Optional<String> account() {
            return open ? Optional.of("Depot") : Optional.empty();
        }

        @Override public Subscription onChange(Runnable listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
    }

    private static final class Practice implements PositionSource {
        final List<Runnable> listeners = new ArrayList<>();
        private List<OwnPosition> held = List.of();

        void hold(Instrument one) {
            held = List.of(new OwnPosition(new AccountId("uebung-1"), "Übungskonto", one, venue(one), BigDecimal.ONE, null, null, "EUR", null, null, null, null, null, null, null, null));
        }

        @Override public List<OwnPosition> read() {
            return held;
        }

        @Override public boolean known() {
            return true;
        }

        @Override public Subscription onChange(Runnable listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
    }

    private static final class Links implements ProductLinks {
        private final Map<String, ProductLink> all = new HashMap<>();
        private final List<Consumer<ProductLink>> listeners = new ArrayList<>();

        void put(Instrument product, ProductLink link) {
            all.put(product.id(), link);
            List.copyOf(listeners).forEach(listener -> listener.accept(link));
        }

        @Override public ProductLink find(Instrument instrument) {
            return all.getOrDefault(instrument.id(), ProductLink.itself(instrument));
        }

        @Override public List<ProductLink> on(Instrument underlying) {
            return List.of();
        }

        @Override public Subscription onChange(Consumer<ProductLink> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }

        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) {
        }

        @Override public void choose(Instrument product, Instrument underlying) {
        }
    }
}
