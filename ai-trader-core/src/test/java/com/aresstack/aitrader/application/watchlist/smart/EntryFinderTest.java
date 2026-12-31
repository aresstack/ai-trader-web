package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.application.watchlist.smart.Invented.BERLIN;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.NOW;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.entry;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.list;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.ref;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntryFinderTest {
    private final Watchlists lists = Invented.lists(list("Meine", entry("A", "Chips")));
    private final List<String> asked = new ArrayList<>();
    private final Map<String, EntryFinder.Found> stored = new HashMap<>();
    private Instant now = NOW;

    private final EntryFinder.Store store = new EntryFinder.Store() {
        @Override public Map<String, EntryFinder.Found> load() {
            return Map.copyOf(stored);
        }

        @Override public void save(Map<String, EntryFinder.Found> found) {
            stored.clear();
            stored.putAll(found);
        }
    };

    /** A broker that knows everything but one security. */
    private EntryFinder finder() {
        Clock clock = new Clock() {
            @Override public java.time.ZoneId getZone() {
                return BERLIN;
            }

            @Override public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override public Instant instant() {
                return now;
            }
        };
        return new EntryFinder(lists::all, security -> {
            String letter = security.key().substring(security.key().length() - 1);
            asked.add(letter);
            if (letter.equals("Z")) throw new IllegalStateException("no answer");
            return letter.equals("X") ? Optional.empty() : Optional.of(entry(letter));
        }, store, clock, Runnable::run, Duration.ZERO);
    }

    @Test void whatStandsOnAListOfTheUserIsTakenFromThere() {
        EntryFinder finder = finder();
        WatchlistEntry found = finder.of(ref("A")).orElseThrow();
        assertEquals("Demo A", found.instrumentName());
        assertEquals("", found.group(), "the group belongs to the list of the user");
        assertTrue(finder.of(new InstrumentRef("id-A", "", "", "")).isPresent(), "a depot may only know the broker's number");
        assertTrue(finder.of(new InstrumentRef("", "DEMO0A", "", "")).isPresent());
        finder.want(List.of(ref("A")));
        assertEquals(List.of(), asked);
    }

    @Test void theBrokerIsAskedOnceAndTheAnswerOutlivesTheProgram() {
        EntryFinder finder = finder();
        AtomicInteger told = new AtomicInteger();
        finder.onChange(told::incrementAndGet);
        assertTrue(finder.of(ref("B")).isEmpty(), "without having been wanted nothing is asked");
        assertTrue(finder.searching(ref("B")));
        finder.want(List.of(ref("B"), ref("C")));
        finder.want(List.of(ref("B"), ref("C")));
        assertEquals(List.of("B", "C"), asked);
        assertEquals(2, told.get());
        assertEquals("Demo B", finder.of(ref("B")).orElseThrow().instrumentName());

        EntryFinder next = finder();
        assertEquals("Demo C", next.of(ref("C")).orElseThrow().instrumentName());
        next.want(List.of(ref("C")));
        assertEquals(2, asked.size());
        now = NOW.plus(Duration.ofDays(20));
        next.want(List.of(ref("C")));
        assertEquals(List.of("B", "C", "C"), asked, "after weeks its venue may be another one");
    }

    @Test void whatNobodyKnowsIsLeftAloneForAWhile() {
        EntryFinder finder = finder();
        finder.want(List.of(ref("X")));
        finder.want(List.of(ref("X")));
        assertEquals(List.of("X"), asked);
        assertFalse(finder.searching(ref("X")), "so nobody waits for it");
        now = NOW.plus(Duration.ofHours(1));
        finder.want(List.of(ref("X")));
        assertEquals(List.of("X", "X"), asked);
    }

    @Test void whoeverWaitsInVainIsToldSo() {
        for (String letter : List.of("X", "Z")) {
            stored.clear();
            EntryFinder finder = finder();
            List<Boolean> waiting = new ArrayList<>();
            finder.onChange(() -> waiting.add(finder.searching(ref(letter))));
            finder.want(List.of(ref(letter)));
            assertEquals(List.of(false), waiting, letter);
            finder.want(List.of(ref("B")));
            assertEquals(2, waiting.size(), "once is enough");
        }
    }

    @Test void withoutAConnectionTheQuestionWaits() {
        EntryFinder finder = finder();
        finder.online(false);
        finder.want(List.of(ref("B")));
        assertEquals(List.of(), asked);
        assertTrue(finder.searching(ref("B")));
        finder.online(true);
        assertEquals(List.of("B"), asked);
    }
}
