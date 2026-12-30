package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.application.watchlist.StarLists.Look;
import com.aresstack.aitrader.application.watchlist.StarLists.Standing;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which of the user's lists a star speaks of: the standard list, else those on screen, else all of them. */
class StarListsTest {
    private Watchlists watchlists;
    private Optional<String> kept = Optional.empty();
    private StarLists stars;

    private static WatchlistEntry entry(String letter) {
        return new WatchlistEntry("Demo " + letter, new Listing(new ListingId(letter + ".NNM"), "id-" + letter, "NNM", "Nasdaq", "USD", null), "XX000000000" + letter);
    }

    private static Watchlist list(String name, String... letters) {
        return new Watchlist(name, name, List.of(letters).stream().map(StarListsTest::entry).toList());
    }

    private static Watchlist index(String name, String... letters) {
        return list(name, letters).withIndex(new IndexWatchlistLink("XX0000INDEX0", name, Instant.EPOCH, Instant.EPOCH));
    }

    private void given(Watchlist... lists) {
        watchlists = new Watchlists(new WatchlistStore() {
            private List<Watchlist> stored = List.of(lists);

            @Override public List<Watchlist> load() {
                return stored;
            }

            @Override public void save(List<Watchlist> all) {
                stored = all;
            }
        });
        stars = again();
    }

    /** As after another start of the program. */
    private StarLists again() {
        return new StarLists(watchlists, new StarLists.Store() {
            @Override public Optional<String> load() {
                return kept;
            }

            @Override public void save(Optional<String> id) {
                kept = id;
            }
        });
    }

    private Standing of(String letter) {
        return stars.of("id-" + letter, "XX000000000" + letter);
    }

    private static List<String> names(List<Watchlist> lists) {
        return lists.stream().map(Watchlist::name).toList();
    }

    @Test void theListOnScreenIsMeantAndTheStarFollowsIt() {
        given(list("Eins", "A"), list("Zwei"));
        stars.shown("window", "Eins");
        assertEquals(Look.FULL, of("A").look());
        assertEquals("Eins", of("A").only().orElseThrow().name());
        stars.shown("window", "Zwei");
        assertEquals(Look.EMPTY, of("A").look(), "on the list on screen it does not stand");
        assertEquals("Zwei", of("A").only().orElseThrow().name());
        assertEquals("Zu „Zwei“ hinzufügen\nSteht schon auf „Eins“.\nRechtsklick zeigt alle Listen.", of("A").tip());
    }

    @Test void ofSeveralListsOnScreenTheStarSaysWhetherItIsOnSomeOrOnAll() {
        given(list("Eins", "A", "B"), list("Zwei", "A"), list("Drei", "C"));
        stars.shown("left", "Eins");
        stars.shown("right", "Zwei");
        assertEquals(List.of("Eins", "Zwei"), names(of("A").counted()));
        assertEquals(List.of("Drei"), names(of("A").others()));
        assertEquals(Look.FULL, of("A").look());
        assertEquals(Look.PARTLY, of("B").look());
        assertEquals(Look.EMPTY, of("C").look(), "a list nobody sees does not count");
        assertTrue(of("B").only().isEmpty(), "the user has to choose");
        assertEquals("Steht auf „Eins“ und „Zwei“.", of("A").tip());
        assertEquals("Steht auf „Eins“, nicht auf „Zwei“.", of("B").tip());
        assertEquals("Zur Watchlist hinzufügen\nSteht schon auf „Drei“.", of("C").tip());
    }

    @Test void theSameListInTwoWindowsCountsOnceUntilBothAreGone() {
        given(list("Eins"), list("Zwei"));
        stars.shown("left", "Eins");
        stars.shown("right", "Eins");
        assertEquals("Eins", of("A").only().orElseThrow().name());
        stars.shown("left", null);
        assertEquals("Eins", of("A").only().orElseThrow().name());
        stars.shown("right", null);
        assertEquals(List.of("Eins", "Zwei"), names(of("A").counted()), "with none on screen all of them count");
    }

    @Test void theStandardListCountsAloneAlsoWhileOthersAreOnScreen() {
        given(list("Eins", "A"), list("Zwei"));
        stars.shown("window", "Eins");
        stars.standard("Zwei");
        assertEquals("Zwei", of("A").only().orElseThrow().name());
        assertEquals(Look.EMPTY, of("A").look());
        assertEquals("Zur Standardliste „Zwei“ hinzufügen\nSteht schon auf „Eins“.\nRechtsklick zeigt alle Listen.", of("A").tip());
        stars.standard("Eins");
        assertEquals("Aus der Standardliste „Eins“ entfernen\nRechtsklick zeigt alle Listen.", of("A").tip());
        assertEquals("Eins", again().standard().orElseThrow().name(), "the next start still knows it");
        stars.standard(null);
        assertTrue(stars.standard().isEmpty());
        assertTrue(again().standard().isEmpty());
    }

    @Test void withoutItsListThereIsNoStandardAndItComesBackWithTheList() {
        given(list("Eins"), list("Zwei"));
        stars.standard("Zwei");
        Watchlist two = watchlists.find("Zwei").orElseThrow();
        watchlists.delete("Zwei");
        assertTrue(stars.standard().isEmpty());
        assertEquals("Eins", of("A").only().orElseThrow().name());
        watchlists.insert(two, 1);
        assertEquals("Zwei", stars.standard().orElseThrow().name());
    }

    @Test void aListThatFollowsAnIndexIsNeverMeant() {
        given(index("Demo-Index", "A"), list("Eins"));
        stars.shown("window", "Demo-Index");
        assertEquals(Look.EMPTY, of("A").look());
        assertEquals("Eins", of("A").only().orElseThrow().name());
        stars.standard("Demo-Index");
        assertTrue(stars.standard().isEmpty());
        watchlists.add(null, entry("B"));
        assertEquals(1, watchlists.find("Eins").orElseThrow().entries().size(), "what is added without a name goes to a list of the user");
    }

    @Test void whoHasOnlyIndexListsGetsOneOfHisOwn() {
        given(index("Demo-Index", "A"));
        assertTrue(of("B").counted().isEmpty());
        assertEquals("Zur Watchlist hinzufügen", of("B").tip());
        watchlists.add(null, entry("B"));
        assertEquals(List.of("Demo-Index", Watchlists.DEFAULT_NAME), names(watchlists.all()));
        assertEquals(Look.FULL, of("B").look());
    }

    @Test void withoutANameTheListIsMeantThatTheStarMeans() {
        given(list("Eins"), list("Zwei"), list("Drei"));
        assertEquals("Eins", watchlists.target(null).name());
        stars.shown("window", "Zwei");
        assertEquals("Zwei", watchlists.target(null).name());
        stars.standard("Drei");
        assertEquals("Drei", watchlists.target(null).name());
    }

    @Test void anotherVenueIsTheSameSecurity() {
        given(list("Eins", "A"));
        assertEquals(Look.FULL, stars.of("id-A", "").look());
        assertEquals(Look.FULL, stars.of("another number", "xx000000000a").look());
        assertEquals(Look.EMPTY, stars.of("another number", "").look());
    }

    @Test void manyListsAreNotAllNamed() {
        given(list("Eins", "A"), list("Zwei", "A"), list("Drei", "A"), list("Vier", "A"), list("Fünf", "A"), list("Sechs"));
        assertEquals("Steht auf „Eins“, „Zwei“, „Drei“ und 2 weiteren, nicht auf „Sechs“.", of("A").tip());
    }

    @Test void theStarsAreToldOnlyWhenSomethingChanges() {
        given(list("Eins"), list("Zwei"));
        AtomicInteger told = new AtomicInteger();
        List<Look> seen = new ArrayList<>();
        var subscription = stars.onChange(() -> {
            told.incrementAndGet();
            seen.add(of("A").look());
        });
        stars.shown("window", "Eins");
        stars.shown("window", "Eins");
        stars.shown("another", "Eins");
        assertEquals(1, told.get(), "the same list again is nothing new");
        watchlists.add("Eins", entry("A"));
        stars.standard("Zwei");
        stars.standard("Zwei");
        assertEquals(3, told.get());
        assertEquals(List.of(Look.EMPTY, Look.FULL, Look.EMPTY), seen);
        subscription.close();
        stars.standard(null);
        assertEquals(3, told.get());
        assertFalse(of("A").standard());
    }
}
