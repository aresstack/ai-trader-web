package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.watchlist.WatchDates;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.aresstack.aitrader.application.watchlist.smart.Invented.BERLIN;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.CLOCK;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.NOW;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.entry;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.grouped;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.index;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.isin;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.list;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.names;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmartListsTest {
    private static final LocalDate TODAY = LocalDate.ofInstant(NOW, BERLIN);

    private final Invented.Depot depot = new Invented.Depot();

    /** A broker that knows everything but one security. */
    private static EntryFinder finder(Watchlists lists) {
        return new EntryFinder(lists::all, security -> {
            String letter = security.key().substring(security.key().length() - 1);
            return letter.equals("X") ? Optional.empty() : Optional.of(entry(letter));
        }, EntryFinder.Store.inMemory(), CLOCK, Runnable::run, Duration.ZERO);
    }

    @Test void aHiddenListIsHiddenEverywhereUntilItIsBroughtBack() {
        AtomicReference<Set<String>> stored = new AtomicReference<>(Set.of());
        SmartLists.Store store = new SmartLists.Store() {
            @Override public Set<String> load() {
                return stored.get();
            }

            @Override public void save(Set<String> hidden) {
                stored.set(hidden);
            }
        };
        SmartLists lists = new SmartLists(store);
        AtomicInteger told = new AtomicInteger();
        lists.onChange(told::incrementAndGet);
        MoversList movers = new MoversList(Invented.lists());
        lists.register(new RecentList(new RecentlyViewed(RecentlyViewed.Store.inMemory(), Runnable::run)));
        lists.register(movers);
        lists.show(movers.id(), false);
        lists.show(movers.id(), false);
        assertEquals(3, told.get(), "two new lists and one that went away");
        assertEquals(List.of("Zuletzt angesehen"), lists.visible().stream().map(SmartList::name).toList());
        assertEquals(2, lists.all().size());
        assertTrue(lists.find(movers.id()).isPresent());
        assertFalse(new SmartLists(store).visible(movers.id()), "also after the next start");
        lists.show(movers.id(), true);
        assertEquals(Set.of(), stored.get());

        assertTrue(SmartLists.automatic("auto:something that was once offered"));
        assertFalse(SmartLists.automatic("Meine") || SmartLists.automatic(null));
        assertThrows(IllegalArgumentException.class, () -> lists.register(new SmartList() {
            @Override public String id() {
                return "Meine";
            }

            @Override public String name() {
                return "";
            }

            @Override public String about() {
                return "";
            }

            @Override public List<com.aresstack.aitrader.domain.WatchlistEntry> entries() {
                return List.of();
            }

            @Override public String nothing() {
                return "";
            }

            @Override public com.aresstack.aitrader.application.port.Subscription follow(Runnable changed) {
                return () -> { };
            }
        }));
    }

    @Test void theDepotShowsWhatIsHeldAndSaysWhyItIsEmpty() {
        DepotList list = new DepotList(depot, finder(Invented.lists(list("Meine", entry("C", "Chips")))));
        assertEquals("Dein Depot erscheint hier, sobald du angemeldet bist.", list.nothing());
        AtomicInteger told = new AtomicInteger();
        var one = list.follow(told::incrementAndGet);
        var other = list.follow(() -> { });
        assertEquals(1, depot.listeners(), "two windows need no more than one");
        depot.open("demo");
        assertEquals("In deinem Depot liegt gerade nichts.", list.nothing());
        depot.open(PracticeAccounts.numbered(1).value());
        assertEquals("In deinem Übungskonto liegt gerade nichts.", list.nothing());
        depot.open("demo", "D", "C", "X", "A");
        assertEquals(List.of("Demo A", "Demo C", "Demo D"), names(list), "by name, whatever order the bank has");
        assertEquals(List.of("", "", ""), list.entries().stream().map(entry -> entry.group()).toList());
        depot.open("demo", "X");
        assertEquals("Zu den Werten aus deinem Depot nennt der Broker gerade keinen Handelsplatz.", list.nothing());
        assertTrue(told.get() >= 4);
        one.close();
        one.close();
        assertEquals(1, depot.listeners(), "the other window still shows it");
        other.close();
        assertEquals(0, depot.listeners());
    }

    @Test void whatMovesIsLookedForOnTheUsersOwnListsOnly() {
        Watchlists own = Invented.lists(list("Meine", entry("B"), entry("A", "Chips")), index("Demo-Index", entry("Z")), list("Zweite", entry("A"), entry("C")));
        MoversList list = new MoversList(own);
        assertEquals(List.of("Demo B", "Demo A", "Demo C"), names(list), "each once, without the members of an index");
        assertEquals(SmartList.Order.MOVE, list.order());
        assertEquals(20, list.limit());
        assertFalse(list.brings(), "they stand on a list already");
        AtomicInteger told = new AtomicInteger();
        try (var window = list.follow(told::incrementAndGet)) {
            own.add("Meine", entry("D"));
        }
        own.add("Meine", entry("E"));
        assertEquals(1, told.get());
        assertEquals("Auf deinen eigenen Listen steht noch nichts.", new MoversList(Invented.lists(list("Leer"))).nothing());
    }

    @Test void theReportsOfTheWeekStandDayByDay() {
        EventCalendar calendar = new EventCalendar(CLOCK);
        report(calendar, "A", TODAY, MarketPhase.AFTER_CLOSE);
        report(calendar, "B", TODAY, MarketPhase.BEFORE_OPEN);
        report(calendar, "C", TODAY.plusDays(1), MarketPhase.UNKNOWN);
        report(calendar, "D", TODAY.plusDays(5), MarketPhase.UNKNOWN);
        report(calendar, "E", TODAY.plusDays(20), MarketPhase.UNKNOWN);
        report(calendar, "F", TODAY.minusDays(1), MarketPhase.AFTER_CLOSE);
        report(calendar, "G", TODAY.plusDays(2), MarketPhase.UNKNOWN);
        Watchlists own = Invented.lists(list("Meine", entry("F"), entry("E"), entry("D", "Chips"), entry("C"), entry("B"), entry("A")));
        depot.open("demo", "G");
        ReportsList list = new ReportsList(own, depot, finder(own), new WatchDates(calendar, Runnable::run), () -> TODAY);
        assertEquals("Die Termine deiner Werte werden nachgesehen …", list.nothing());
        try (var window = list.follow(() -> { })) {
            assertEquals(List.of("[Heute]", "Demo B", "Demo A", "[Morgen]", "Demo C", "[Freitag, 18. Dezember]", "Demo G", "[Montag, 21. Dezember]", "Demo D",
                    "[Schon gemeldet]", "Demo F"), grouped(list), "before the opening comes first; the depot counts as well");
            Watchlist all = own.all().getFirst();
            own.replace(all.withEntries(List.of(entry("E"))));
            depot.open("demo");
            assertEquals(List.of(), grouped(list));
            assertEquals("In den nächsten sieben Tagen meldet keiner deiner Werte Zahlen.", list.nothing());
        }
    }

    private static void report(EventCalendar calendar, String letter, LocalDate day, MarketPhase phase) {
        EventSource source = new EventSource("Test", "", NOW);
        calendar.record(List.of(new MarketEvent(EventKind.EARNINGS_RELEASE, EventSubject.ofIsin(isin(letter)), EventTiming.us(day, phase), EventStatus.CONFIRMED,
                source, "", EventDetails.NONE)));
    }
}
