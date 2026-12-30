package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.WatchHint.Symbol;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.application.watchlist.Watching.ENTRY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WatchHintsTest {
    private static WatchHint hint(int rank, String text) {
        return new WatchHint(rank, Symbol.IDEA, text, "");
    }

    @Test void theMostUrgentHintWinsWhoeverSaysIt() {
        WatchHints hints = new WatchHints();
        hints.register(value -> List.of(hint(WatchHint.KNOW, "im Depot")));
        hints.register(value -> { throw new IllegalStateException("broken"); });
        hints.register(value -> List.of(hint(WatchHint.TODAY, "Zahlen heute"), hint(WatchHint.LOOK, "Kaufidee")));
        Watched value = Watching.watched(null);
        List<WatchHint> found = hints.of(value);
        assertEquals(List.of("Zahlen heute", "Kaufidee", "im Depot"), Watching.texts(found), "a broken source takes nobody else's away");
        assertEquals("Zahlen heute", value.withHints(found).hint().orElseThrow().text());
        assertTrue(found.getFirst().attention());
        assertFalse(found.get(1).attention());
        assertEquals("im Depot", found.getLast().detail(), "without a detail the text stands for itself");
        assertThrows(IllegalArgumentException.class, () -> hint(50, " "));
    }

    @Test void aListTellsFirstWhyAValueStandsOnItUnlessSomethingIsUrgent() {
        WatchHint idea = new WatchHint(WatchHint.SOON + 8, WatchHint.Symbol.IDEA, "Kaufidee über 105,00 $", null);
        WatchHint news = new WatchHint(WatchHint.LOOK, WatchHint.Symbol.NEWS, "Analysten vor 2 Std.", null);
        WatchHint high = new WatchHint(WatchHint.KNOW, WatchHint.Symbol.HIGH, "nahe am Jahreshoch", null);
        Watched value = Watching.watched(Watching.price("101", "100")).withHints(List.of(news, idea, high));
        assertEquals(news, value.led(Set.of()).hint().orElseThrow());
        assertEquals(List.of(idea, news, high), value.led(Set.of(WatchHint.Symbol.IDEA, WatchHint.Symbol.PULLBACK)).hints());

        WatchHint alarm = new WatchHint(WatchHint.ACT, WatchHint.Symbol.ALARM, "Alarm ausgelöst", null);
        assertEquals(alarm, value.withHints(List.of(alarm, news, idea)).led(Set.of(WatchHint.Symbol.IDEA)).hint().orElseThrow());
    }

    @Test void sourcesFollowTheValuesOfEveryWindowOnce() {
        WatchHints hints = new WatchHints();
        List<List<WatchlistEntry>> followed = new ArrayList<>();
        AtomicInteger closed = new AtomicInteger();
        Runnable[] changed = new Runnable[1];
        Subscription source = hints.register(new WatchHints.Source() {
            @Override public List<WatchHint> hints(Watched value) { return List.of(); }
            @Override public void follow(List<WatchlistEntry> entries) { followed.add(entries); }
            @Override public Subscription onChange(Runnable listener) {
                changed[0] = listener;
                return closed::incrementAndGet;
            }
        });
        WatchlistEntry other = new WatchlistEntry("Other", new Listing(new ListingId("OTHER.ETR"), "OTHER", "ETR", "Xetra", "EUR", null));
        Object first = new Object();
        Object second = new Object();
        hints.follow(first, List.of(ENTRY));
        hints.follow(second, List.of(ENTRY, other));
        assertEquals(List.of(ENTRY, other), followed.getLast());
        hints.follow(second, List.of());
        assertEquals(List.of(ENTRY), followed.getLast(), "a closed window is forgotten");

        AtomicInteger told = new AtomicInteger();
        Subscription listener = hints.onChange(told::incrementAndGet);
        changed[0].run();
        assertEquals(1, told.get());
        listener.close();
        source.close();
        assertEquals(1, closed.get());
        assertEquals(1, told.get());
        List<List<WatchlistEntry>> late = new ArrayList<>();
        hints.register(new WatchHints.Source() {
            @Override public List<WatchHint> hints(Watched value) { return List.of(); }
            @Override public void follow(List<WatchlistEntry> entries) { late.add(entries); }
        });
        assertEquals(List.of(List.of(ENTRY)), late, "a source that joins later hears at once what is watched");
    }
}
