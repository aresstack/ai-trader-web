package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.WatchlistPlace;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From which day and price on a value is measured: the first price after it was added, once and for all. */
class WatchlistsStartTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 12);

    private final List<List<Watchlist>> saved = new ArrayList<>();
    private final Watchlists watchlists = new Watchlists(new WatchlistStore() {
        @Override public List<Watchlist> load() {
            return saved.isEmpty() ? List.of() : saved.getLast();
        }

        @Override public void save(List<Watchlist> lists) {
            saved.add(lists);
        }
    });

    private static WatchlistEntry entry(String id) {
        return new WatchlistEntry("Demo " + id, new Listing(new ListingId(id + ".ETR"), id, "ETR", "Xetra", "EUR", null));
    }

    private static ListingId id(String id) {
        return new ListingId(id + ".ETR");
    }

    @Test void theFirstPriceIsNotedInEveryListAndNeverReplaced() {
        String first = watchlists.create("Erste").id(), second = watchlists.create("Zweite").id();
        watchlists.add(first, entry("A"));
        watchlists.add(first, entry("B"));
        watchlists.add(second, entry("A"));
        int writes = saved.size();
        assertTrue(watchlists.startWatching(Map.of(id("A"), new BigDecimal("50")), DAY));
        assertEquals(writes + 1, saved.size(), "both lists are written in one go");
        for (String list : List.of(first, second)) {
            WatchlistEntry started = watchlists.find(list).orElseThrow().entries().getFirst();
            assertEquals(Optional.of(DAY), started.since());
            assertEquals(Optional.of(new BigDecimal("50")), started.startPrice());
        }
        assertTrue(watchlists.find(first).orElseThrow().entries().getLast().since().isEmpty(), "no price has come for the other one");

        assertFalse(watchlists.startWatching(Map.of(id("A"), new BigDecimal("60")), DAY.plusDays(3)));
        assertEquals(Optional.of(new BigDecimal("50")), watchlists.find(first).orElseThrow().entries().getFirst().startPrice());
    }

    @Test void theStartSurvivesAMoveToAnotherGroupButNotTheWayOffTheList() {
        String list = watchlists.create("Erste").id();
        watchlists.add(list, entry("A"));
        watchlists.startWatching(Map.of(id("A"), new BigDecimal("50")), DAY);
        watchlists.update(list, current -> current.regroup(List.of(id("A")), "Chips"));
        assertEquals(Optional.of(DAY), watchlists.find(list).orElseThrow().entries().getFirst().since());
        watchlists.update(list, current -> current.withEntries(List.of()));
        watchlists.add(list, entry("A"));
        assertTrue(watchlists.find(list).orElseThrow().entries().getFirst().since().isEmpty(), "who adds a value again starts again");
    }

    @Test void theStartGoesAlongToAnotherList() {
        String first = watchlists.create("Erste").id(), second = watchlists.create("Zweite").id();
        for (String name : List.of("A", "B", "C")) watchlists.add(first, entry(name));
        watchlists.startWatching(Map.of(id("A"), new BigDecimal("50"), id("B"), new BigDecimal("60")), DAY);
        watchlists.add(second, new WatchlistEntry("Demo B", new Listing(new ListingId("B.FRA"), "B", "FRA", "Frankfurt", "EUR", null)));
        int writes = saved.size();
        watchlists.move(first, second, List.of(id("B"), id("A")), null);
        assertEquals(writes + 1, saved.size(), "both lists are written in one go");
        assertEquals(List.of("C.ETR"), venues(first));
        assertEquals(List.of("B.FRA", "A.ETR"), venues(second), "what stands there already is not added on another venue");
        assertEquals(Optional.of(DAY), watchlists.find(second).orElseThrow().entries().getLast().since());
    }

    @Test void whatStandsOnTheOtherListAlreadyGoesToThePlaceThatIsNamed() {
        String first = watchlists.create("Erste").id(), second = watchlists.create("Zweite").id();
        for (String name : List.of("A", "B")) watchlists.add(first, entry(name));
        for (String name : List.of("C", "D", "B")) watchlists.add(second, entry(name));
        watchlists.move(first, second, List.of(id("B"), id("A")), new WatchlistPlace("", id("D")));
        assertEquals(List.of(), venues(first));
        assertEquals(List.of("C.ETR", "B.ETR", "A.ETR", "D.ETR"), venues(second));
    }

    @Test void aListThatFollowsAnIndexGivesNothingAwayAndTakesNothing() {
        String own = watchlists.create("Eigene").id(), index = watchlists.create("Index").id();
        watchlists.update(index, current -> new Watchlist(index, "Index", List.of(entry("A"), entry("B")), new IndexWatchlistLink("XX000000IDX1", "Demo-Index", Instant.EPOCH, Instant.EPOCH)));
        watchlists.add(own, entry("C"));
        assertThrows(IllegalArgumentException.class, () -> watchlists.move(index, own, List.of(id("A")), null));
        assertThrows(IllegalArgumentException.class, () -> watchlists.move(own, index, List.of(id("C")), null));
        watchlists.move(index, index, List.of(id("B")), new WatchlistPlace("Chips", null));
        assertEquals(List.of("B.ETR", "A.ETR"), venues(index), "it can be arranged all the same");
    }

    private List<String> venues(String list) {
        return watchlists.find(list).orElseThrow().entries().stream().map(entry -> entry.listing().id().value()).toList();
    }

    @Test void membersOfAnIndexHaveNoStart() {
        String list = watchlists.create("Index").id();
        watchlists.update(list, current -> new Watchlist(list, "Index", List.of(entry("A")), new IndexWatchlistLink("XX000000IDX1", "Demo-Index", Instant.EPOCH, Instant.EPOCH)));
        assertFalse(watchlists.startWatching(Map.of(id("A"), new BigDecimal("50")), DAY));
        assertFalse(watchlists.startWatching(Map.of(), DAY));
    }
}
