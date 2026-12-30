package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.TradeTick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The trades of a window stay useful: before the opening, for a security hardly anybody trades, and when a long list is cut off. */
class TradeFeedTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Listing XETRA = new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Xetra", "EUR", null),
            GETTEX = new Listing(new ListingId("DEMO.GTX"), "DEMO", "GTX", "gettex", "EUR", null),
            BANK = new Listing(new ListingId("DEMO.XYZ"), "DEMO", "XYZ", "Musterbank", "EUR", null);
    private static final Instrument SHARE = new Instrument("DEMO", "Demo AG", "", "EUR", "DE000DEMO001", "DEMO01", null, List.of("ETR", "GTX"), "", "Aktie", "");

    /** A provider that remembers what it was asked, and answers when the test says so. */
    private static final class Provider {
        private final List<Instant> starts = new ArrayList<>();
        private final List<Consumer<TickHistorySnapshot>> listeners = new ArrayList<>();
        private int open;

        void answer(int question, TickHistorySnapshot snapshot) {
            listeners.get(question).accept(snapshot);
        }
    }

    private final Provider provider = new Provider();
    private final List<TickHistorySnapshot> shown = new ArrayList<>();

    private TimeAndSales at(String now) {
        return new TimeAndSales((listing, request, onSnapshot, onError) -> {
            provider.starts.add(request.start());
            provider.listeners.add(onSnapshot);
            provider.open++;
            return () -> provider.open--;
        }, Clock.fixed(Instant.parse(now), BERLIN));
    }

    private TradeFeed follow(String now, Listing listing, TimeAndSalesWindow window) {
        return at(now).follow(SHARE, listing, window, Runnable::run, shown::add, failure -> fail(failure));
    }

    private static TickHistorySnapshot answer(Listing listing, Instant start, Instant first, Duration step, int count) {
        List<TradeTick> ticks = new ArrayList<>();
        for (int i = 0; i < count; i++) ticks.add(new TradeTick(first.plus(step.multipliedBy(i)), BigDecimal.TEN, BigDecimal.ONE));
        return new TickHistorySnapshot(listing, new TickHistoryRequest(start, TickHistoryRequest.DEFAULT_LIMIT), ticks, 0, first);
    }

    private static Instant day(String date) {
        return Instant.parse(date + "T00:00:00Z").minus(Duration.ofHours(1));
    }

    @Test void todayIsTheLastTradingDayUntilTheVenueOpens() {
        // Friday the 18th to Monday the 21st of December.
        assertEquals(day("2026-12-18"), at("2026-12-18T09:00:00Z").starts(SHARE, XETRA, TimeAndSalesWindow.TODAY).getFirst());
        assertEquals(day("2026-12-18"), at("2026-12-20T12:00:00Z").starts(SHARE, XETRA, TimeAndSalesWindow.TODAY).getFirst(), "on Sunday Friday counts");
        assertEquals(day("2026-12-18"), at("2026-12-21T07:30:00Z").starts(SHARE, XETRA, TimeAndSalesWindow.TODAY).getFirst(), "and on Monday until nine");
        assertEquals(day("2026-12-21"), at("2026-12-21T08:00:00Z").starts(SHARE, XETRA, TimeAndSalesWindow.TODAY).getFirst());
        assertEquals(day("2026-12-21"), at("2026-12-21T07:30:00Z").starts(SHARE, GETTEX, TimeAndSalesWindow.TODAY).getFirst(), "gettex already trades");
        assertEquals(day("2026-12-18"), at("2026-12-21T08:00:00Z").starts(SHARE, XETRA, TimeAndSalesWindow.SINCE_YESTERDAY).getFirst(), "the trading day before");
        // Nobody knows the hours of the bank: the whole Monday, and further back where nothing is found, without the weekends.
        assertEquals(Stream.of("2026-12-21", "2026-12-18", "2026-12-16", "2026-12-10").map(date -> LocalDate.parse(date).atStartOfDay(ZoneId.systemDefault()).toInstant()).toList(),
                at("2026-12-21T07:30:00Z").starts(SHARE, BANK, TimeAndSalesWindow.TODAY));
    }

    @Test void theLastMinutesOfAClosedVenueAreThoseBeforeItsClose() {
        assertEquals(List.of(Instant.parse("2026-12-18T09:07:00Z")), at("2026-12-18T09:17:30Z").starts(SHARE, XETRA, TimeAndSalesWindow.TEN_MINUTES));
        Instant evening = at("2026-12-18T20:00:00Z").starts(SHARE, XETRA, TimeAndSalesWindow.SIXTY_MINUTES).getFirst();
        assertTrue(evening.isAfter(Instant.parse("2026-12-18T15:25:00Z")) && evening.isBefore(Instant.parse("2026-12-18T15:45:00Z")), () -> "an hour before the close: " + evening);
        assertEquals(Instant.parse("2026-12-18T20:50:00Z"), at("2026-12-20T12:00:00Z").starts(SHARE, GETTEX, TimeAndSalesWindow.TEN_MINUTES).getFirst());
    }

    @Test void whereNothingWasTradedTheLastTradesBeforeAreFound() {
        try (TradeFeed feed = follow("2026-12-18T11:00:00Z", GETTEX, TimeAndSalesWindow.TODAY)) {
            provider.answer(0, answer(GETTEX, provider.starts.get(0), Instant.EPOCH, Duration.ZERO, 0));
            provider.answer(1, answer(GETTEX, provider.starts.get(1), Instant.EPOCH, Duration.ZERO, 0));
            assertTrue(shown.isEmpty(), "nothing to show yet");
            TickHistorySnapshot found = answer(GETTEX, provider.starts.get(2), Instant.parse("2026-12-15T10:00:00Z"), Duration.ofHours(1), 3);
            provider.answer(2, found);
            assertEquals(List.of(found), shown);
            assertEquals(List.of(day("2026-12-18"), day("2026-12-17"), day("2026-12-15")), provider.starts);
            assertEquals(1, provider.open, "one question at a time");
            // A late answer to a former question is not shown.
            provider.answer(0, answer(GETTEX, provider.starts.get(0), Instant.parse("2026-12-18T10:00:00Z"), Duration.ofHours(1), 1));
            assertEquals(1, shown.size());
        }
        assertEquals(0, provider.open);
    }

    @Test void afterAWeekWithoutATradeTheListIsEmpty() {
        try (TradeFeed feed = follow("2026-12-18T11:00:00Z", GETTEX, TimeAndSalesWindow.TODAY)) {
            for (int i = 0; i < 4; i++) provider.answer(i, answer(GETTEX, provider.starts.get(i), Instant.EPOCH, Duration.ZERO, 0));
            assertEquals(4, provider.starts.size());
            assertEquals(1, shown.size());
            assertTrue(shown.getFirst().ticks().isEmpty());
            // The first trade of the day arrives by itself.
            provider.answer(3, answer(GETTEX, provider.starts.get(3), Instant.parse("2026-12-18T11:00:00Z"), Duration.ZERO, 1));
            assertEquals(2, shown.size());
        }
    }

    @Test void aListCutOffAtItsNewEndIsAskedForAgainFromLater() {
        try (TradeFeed feed = follow("2026-12-18T15:00:00Z", XETRA, TimeAndSalesWindow.TODAY)) {
            Instant opening = Instant.parse("2026-12-18T08:00:00Z");
            // Two thousand trades reach from nine to twenty to ten, and the quote says somebody traded just now.
            TickHistorySnapshot morning = answer(XETRA, provider.starts.getFirst(), opening, Duration.ofMillis(1200), 2000);
            provider.answer(0, morning);
            assertEquals(List.of(morning), shown);
            feed.traded(Instant.parse("2026-12-18T15:00:00Z"));
            assertEquals(2, provider.starts.size());
            assertEquals(Instant.parse("2026-12-18T14:40:00Z"), provider.starts.getLast().plusSeconds(30).truncatedTo(java.time.temporal.ChronoUnit.MINUTES), "half as long as those took");
            // It is busier now: once more.
            provider.answer(1, answer(XETRA, provider.starts.getLast(), Instant.parse("2026-12-18T14:40:00Z"), Duration.ofMillis(400), 2000));
            assertEquals(3, provider.starts.size());
            assertTrue(provider.starts.get(2).isAfter(provider.starts.get(1)));
            TickHistorySnapshot newest = answer(XETRA, provider.starts.getLast(), Instant.parse("2026-12-18T14:53:20Z"), Duration.ofMillis(400), 1000);
            provider.answer(2, newest);
            assertEquals(List.of(morning, newest), shown);
            assertEquals(1, provider.open);
        }
    }

    /** On a busy share the first two thousand trades take four minutes at the opening, and as many take an hour at noon. */
    @Test void whereItHasBecomeQuieterTheListReachesAsFarBackAsOneAnswerHolds() {
        Instant opening = Instant.parse("2026-12-18T08:00:00Z"), last = Instant.parse("2026-12-18T12:00:00Z");
        TimeAndSales source = at("2026-12-18T12:00:00Z");
        try (TradeFeed feed = source.follow(SHARE, XETRA, TimeAndSalesWindow.TODAY, last, Runnable::run, shown::add, failure -> fail(failure))) {
            provider.answer(0, answer(XETRA, provider.starts.getFirst(), opening, Duration.ofMillis(120), 2000));
            assertTrue(shown.isEmpty(), "the time of the last trade was known, so nobody sees the trades of the morning first");
            assertEquals(2, provider.starts.size());
            Instant part = provider.starts.get(1);
            assertEquals(Duration.ofMinutes(2), Duration.between(part, last).plusMillis(60), "half as long as those took");
            // Only 60 trades in these two minutes.
            provider.answer(1, answer(XETRA, part, part, Duration.ofSeconds(2), 60));
            assertEquals(3, provider.starts.size());
            assertTrue(shown.isEmpty());
            Instant wide = provider.starts.get(2);
            assertTrue(Duration.between(wide, last).toMinutes() > 45 && Duration.between(wide, last).toMinutes() < 55, () -> "from " + wide);
            TickHistorySnapshot found = answer(XETRA, wide, wide, Duration.ofSeconds(2), 1500);
            provider.answer(2, found);
            assertEquals(List.of(found), shown);
            // Whatever comes later does not send it to and fro again.
            provider.answer(2, answer(XETRA, wide, wide, Duration.ofSeconds(2), 1501));
            assertEquals(3, provider.starts.size());
            assertEquals(2, shown.size());
            assertEquals(1, provider.open);
        }
    }

    /** Two thousand trades in the first minute and then hardly any: one answer cannot hold both. */
    @Test void itDoesNotGoToAndFroBetweenTooManyAndTooFew() {
        Instant opening = Instant.parse("2026-12-18T08:00:00Z"), last = Instant.parse("2026-12-18T08:06:00Z");
        try (TradeFeed feed = at("2026-12-18T08:06:00Z").follow(SHARE, XETRA, TimeAndSalesWindow.TODAY, last, Runnable::run, shown::add, failure -> fail(failure))) {
            provider.answer(0, answer(XETRA, provider.starts.getFirst(), opening, Duration.ofMillis(30), 2000));
            Instant part = provider.starts.get(1);
            provider.answer(1, answer(XETRA, part, part, Duration.ofSeconds(3), 2));
            assertTrue(provider.starts.get(2).isBefore(opening));
            // The same two thousand again: then it stays with the newest part.
            provider.answer(2, answer(XETRA, provider.starts.get(2), opening, Duration.ofMillis(30), 2000));
            assertEquals(part, provider.starts.get(3));
            provider.answer(3, answer(XETRA, part, part, Duration.ofSeconds(3), 2));
            assertEquals(4, provider.starts.size());
            assertEquals(2, shown.getFirst().ticks().size());
        }
    }

    @Test void itNeverReachesFurtherBackThanTheChosenTime() {
        Instant last = Instant.parse("2026-12-18T15:00:00Z");
        try (TradeFeed feed = at("2026-12-18T15:00:00Z").follow(SHARE, XETRA, TimeAndSalesWindow.TEN_MINUTES, last, Runnable::run, shown::add, failure -> fail(failure))) {
            Instant begins = provider.starts.getFirst();
            assertEquals(Instant.parse("2026-12-18T14:50:00Z"), begins);
            provider.answer(0, answer(XETRA, begins, begins, Duration.ofMillis(30), 2000));
            Instant part = provider.starts.get(1);
            provider.answer(1, answer(XETRA, part, part, Duration.ofSeconds(5), 3));
            assertEquals(List.of(begins, part, begins), provider.starts);
        }
    }

    @Test void aFullListThatReachesTheLastTradeStays() {
        try (TradeFeed feed = follow("2026-12-18T15:00:00Z", XETRA, TimeAndSalesWindow.TODAY)) {
            feed.traded(Instant.parse("2026-12-18T14:59:59Z"));
            provider.answer(0, answer(XETRA, provider.starts.getFirst(), Instant.parse("2026-12-18T14:20:00Z"), Duration.ofMillis(1200), 2000));
            feed.traded(Instant.parse("2026-12-18T15:00:30Z"));
            assertEquals(1, provider.starts.size());
            assertEquals(1, shown.size());
        }
    }
}
