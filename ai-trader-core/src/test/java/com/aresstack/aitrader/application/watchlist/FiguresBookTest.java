package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.application.watchlist.Watching.BERLIN;
import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.NEW_YORK;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FiguresBookTest {
    private static final Listing XETRA = new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Xetra", "EUR", null);

    private final Instant[] now = {EVENING.toInstant()};
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return BERLIN; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now[0]; }
    };
    private final List<String> read = new ArrayList<>();
    private final Map<String, WatchFigures> disk = new HashMap<>();
    private final FiguresBook.Store store = new FiguresBook.Store() {
        @Override public Map<String, WatchFigures> load() { return Map.copyOf(disk); }
        @Override public void save(Map<String, WatchFigures> figures) {
            disk.clear();
            disk.putAll(figures);
        }
    };
    private List<DailyBar> bars = Watching.bars(TODAY);

    private FiguresBook book(FiguresBook.Spotter spotter) {
        return new FiguresBook((listing, from) -> {
            read.add(listing.id().value());
            if (bars == null) throw new IllegalStateException("offline");
            return bars;
        }, spotter, store, clock, Runnable::run, Duration.ZERO);
    }

    @Test void readsWhatIsMissingOnceAndKeepsItForTheNextStart() {
        List<ListingId> told = new ArrayList<>();
        FiguresBook book = book(days -> List.of(new WatchFigures.Pattern("Hammer", "", days.getLast().session(), "")));
        book.onChange(told::add);
        assertTrue(book.of(XETRA).isEmpty());
        book.want(List.of(XETRA, NEW_YORK));
        assertEquals(List.of("DEMO.ETR", "DEMO.NNM"), read, "in the order they are on screen");
        assertEquals(List.of(XETRA.id(), NEW_YORK.id()), told);
        assertEquals("Hammer", book.of(XETRA).orElseThrow().patterns().getFirst().name());
        book.want(List.of(XETRA, NEW_YORK));
        assertEquals(2, read.size());

        FiguresBook next = book(FiguresBook.Spotter.none());
        told.clear();
        next.onChange(told::add);
        next.want(List.of(XETRA));
        assertEquals("Hammer", next.of(XETRA).orElseThrow().patterns().getFirst().name(), "from the last run");
        assertEquals(List.of(XETRA.id()), told);
        assertEquals(2, read.size(), "still up to date, so nobody is asked again");
    }

    @Test void figuresOfARunningDayAreReadAgainAfterItsEnd() {
        now[0] = EVENING.withHour(16).toInstant();
        FiguresBook book = book(null);
        book.want(List.of(XETRA));
        now[0] = EVENING.withHour(17).toInstant();
        book.want(List.of(XETRA));
        assertEquals(1, read.size(), "the day still runs");
        now[0] = EVENING.withHour(18).toInstant();
        book.want(List.of(XETRA));
        assertEquals(2, read.size(), "Xetra has closed");
        now[0] = EVENING.plusDays(1).withHour(7).toInstant();
        book.want(List.of(XETRA));
        assertEquals(2, read.size(), "nothing new before the next opening");
        now[0] = EVENING.plusDays(1).withHour(10).toInstant();
        book.want(List.of(XETRA));
        assertEquals(3, read.size());
    }

    @Test void waitsForAConnectionAndLeavesAFailedListingAlone() {
        FiguresBook book = book(null);
        book.online(false);
        book.want(List.of(XETRA));
        assertEquals(List.of(), read);
        book.online(true);
        assertEquals(List.of("DEMO.ETR"), read, "asked for while offline, read when connected");

        bars = null;
        book.want(List.of(NEW_YORK));
        book.want(List.of(NEW_YORK));
        assertEquals(2, read.size(), "a failure is not repeated with every look");
        now[0] = now[0].plus(Duration.ofMinutes(21));
        bars = Watching.bars(TODAY);
        book.want(List.of(NEW_YORK));
        assertTrue(book.of(NEW_YORK).isPresent());
        bars = List.of();
        now[0] = now[0].plus(Duration.ofDays(1));
        book.want(List.of(NEW_YORK));
        assertTrue(book.of(NEW_YORK).isPresent(), "an empty answer does not take away what is known");
    }
}
