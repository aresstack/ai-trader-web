package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.application.watchlist.smart.Invented.isin;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.listing;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.names;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecentlyViewedTest {
    private List<WatchlistEntry> stored = List.of();
    private final RecentlyViewed.Store store = new RecentlyViewed.Store() {
        @Override public List<WatchlistEntry> load() {
            return stored;
        }

        @Override public void save(List<WatchlistEntry> entries) {
            stored = entries;
        }
    };
    private final RecentlyViewed viewed = new RecentlyViewed(store, Runnable::run);

    private static Instrument instrument(String letter) {
        return new Instrument("id-" + letter, "Demo " + letter, "NNM", "USD", isin(letter), "DEMO0" + letter, null, List.of());
    }

    private void view(String... letters) {
        for (String letter : letters) viewed.viewed(instrument(letter), listing(letter, "NNM"));
    }

    @Test void theLastOneStandsFirstAndEachOnlyOnce() {
        AtomicInteger told = new AtomicInteger();
        viewed.onChange(told::incrementAndGet);
        view("A", "B", "B", "C", "A");
        assertEquals(List.of("Demo A", "Demo C", "Demo B"), viewed.latest().stream().map(WatchlistEntry::instrumentName).toList());
        assertEquals(4, told.get(), "looking on at the same one is no news");
        viewed.viewed(instrument("C"), listing("C", "GER"));
        assertEquals(3, viewed.latest().size());
        assertEquals("GER", viewed.latest().getFirst().listing().venue(), "the venue is the one looked at last");
        viewed.viewed(instrument("D"), null);
        assertEquals(3, viewed.latest().size(), "without a venue there is no price to show");
    }

    @Test void theNextRunRemembersThemButNotForever() {
        for (int i = 0; i < RecentlyViewed.KEPT + 5; i++) {
            viewed.viewed(new Instrument("id-" + i, "Demo " + i, "NNM", "USD"), listing(String.valueOf(i), "NNM"));
        }
        assertEquals(RecentlyViewed.KEPT, viewed.latest().size());
        assertEquals("Demo 29", new RecentlyViewed(store, Runnable::run).latest().getFirst().instrumentName());
    }

    @Test void onScreenEveryValueKeepsItsPlace() {
        view("A", "B", "C");
        RecentList list = new RecentList(viewed);
        assertTrue(list.id().startsWith(SmartList.PREFIX));
        assertEquals(List.of("Demo C", "Demo B", "Demo A"), names(list));
        AtomicInteger told = new AtomicInteger();
        var window = list.follow(told::incrementAndGet);
        view("A");
        assertEquals(List.of("Demo C", "Demo B", "Demo A"), names(list), "a click on the last row does not make it the first");
        view("D");
        assertEquals(List.of("Demo D", "Demo C", "Demo B", "Demo A"), names(list));
        assertEquals(2, told.get());
        window.close();
        assertEquals(List.of("Demo D", "Demo A", "Demo C", "Demo B"), names(list), "the next time they stand in their order");
        view("B");
        assertEquals(2, told.get(), "nobody is told any more");
    }

    @Test void aListOpenedWhileItWasEmptyKeepsItsOrderAsWell() {
        RecentList list = new RecentList(viewed);
        var window = list.follow(() -> { });
        assertEquals(List.of(), names(list));
        view("A");
        assertEquals(List.of("Demo A"), names(list));
        view("B");
        assertEquals(List.of("Demo B", "Demo A"), names(list));
        view("A");
        assertEquals(List.of("Demo B", "Demo A"), names(list));
        window.close();
        assertEquals(List.of("Demo A", "Demo B"), names(list));
    }

    @Test void aBrokenFileIsNoReasonToFail() {
        RecentlyViewed.Store broken = new RecentlyViewed.Store() {
            @Override public List<WatchlistEntry> load() {
                throw new IllegalStateException("damaged");
            }

            @Override public void save(List<WatchlistEntry> entries) {
                throw new IllegalStateException("full");
            }
        };
        RecentlyViewed another = new RecentlyViewed(broken, Runnable::run);
        another.viewed(instrument("A"), listing("A", "NNM"));
        assertEquals(1, new ArrayList<>(another.latest()).size());
    }
}
