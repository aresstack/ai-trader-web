package com.aresstack.aitrader.adapter.finviz.calendar;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.events.EventKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinvizCalendarTest {
    /** Monday, 11:00 in New York. */
    private Instant now = Instant.parse("2027-01-18T16:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Europe/Berlin"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 18);
    private final List<String> asked = new ArrayList<>();
    private final List<Duration> pauses = new ArrayList<>();
    private int status = 200;
    private int earningsPages = 1;
    @TempDir Path folder;

    private FinvizHttp.Response answer(URI address) {
        String text = address.toString();
        asked.add(text.substring("https://finviz.com/calendar/".length()));
        if (status != 200) return new FinvizHttp.Response(status, "");
        String day = text.replaceAll(".*dateFrom=([0-9-]+).*", "$1");
        int page = text.contains("&page=") ? Integer.parseInt(text.replaceAll(".*&page=", "")) : 1;
        if (text.contains("/earnings")) {
            return new FinvizHttp.Response(200, Pages.earnings(page, earningsPages, Pages.report("TST" + page, day + "T16:30:00", false, "1.0", "null")));
        }
        if (text.contains("/dividends")) {
            return new FinvizHttp.Response(200, Pages.dividends(page, 1, Pages.exDay("TSTD", day, "0.25", "null")));
        }
        return new FinvizHttp.Response(200, Pages.economic(List.of(Pages.release("Testindex", day + "T08:30:00", "Dec", null, "2.9%", "3.0%", false))));
    }

    private FinvizCalendar calendar() {
        return new FinvizCalendar(this::answer, clock, folder.resolve("fetches.properties"), pauses::add);
    }

    private static EventQuery day(LocalDate day, EventKind... kinds) {
        return EventQuery.day(day).ofKinds(kinds.length == 0 ? null : EnumSet.copyOf(List.of(kinds)));
    }

    @Test void oneDayIsReadWithOneRequestPerCalendarAndAPauseBetween() {
        EventFeed feed = calendar().load(day(TODAY));
        assertEquals(List.of("economic?dateFrom=2027-01-18", "earnings?dateFrom=2027-01-18", "dividends?dateFrom=2027-01-18"), asked);
        assertEquals(3, feed.events().size());
        assertEquals(2, pauses.size());
        assertTrue(pauses.stream().allMatch(pause -> pause.compareTo(Duration.ofSeconds(1)) >= 0));
        assertTrue(feed.answered());
        assertFalse(feed.more());
        assertEquals(3, feed.coverage().size());
        assertTrue(feed.coverage().stream().anyMatch(entry -> entry.covers(EventKind.ECONOMIC_RELEASE, TODAY.plusDays(4))));
    }

    @Test void onlyTheKindsAskedForAreRead() {
        calendar().load(day(TODAY, EventKind.EARNINGS_RELEASE));
        assertEquals(List.of("earnings?dateFrom=2027-01-18"), asked);
    }

    @Test void furtherPagesOfADayFollowTheCountOnTheFirstPage() {
        earningsPages = 3;
        EventFeed feed = calendar().load(day(TODAY, EventKind.EARNINGS_RELEASE));
        assertEquals(List.of("earnings?dateFrom=2027-01-18", "earnings?dateFrom=2027-01-18&page=2", "earnings?dateFrom=2027-01-18&page=3"), asked);
        assertEquals(3, feed.events().size());
    }

    @Test void aDayWithMorePagesThanAreReadIsNotClaimedAsCovered() {
        earningsPages = FinvizCalendar.MAX_PAGES + 3;
        EventFeed feed = calendar().load(day(TODAY, EventKind.EARNINGS_RELEASE));
        assertEquals(FinvizCalendar.MAX_PAGES, asked.size());
        assertEquals(FinvizCalendar.MAX_PAGES, feed.events().size());
        assertTrue(feed.coverage().isEmpty());
        assertTrue(feed.warnings().stream().anyMatch(warning -> warning.contains("mehr Seiten")), feed.warnings().toString());
    }

    @Test void aFreshPageIsNotAskedForAgainAndThatIsAnAnswerNotAnEmptySource() {
        FinvizCalendar calendar = calendar();
        calendar.load(day(TODAY));
        asked.clear();
        now = now.plus(Duration.ofMinutes(20));
        EventFeed again = calendar.load(day(TODAY));
        assertTrue(asked.isEmpty());
        assertTrue(again.events().isEmpty());
        assertTrue(again.answered());
        assertTrue(again.coverage().isEmpty());
        // Today's report dates and the running week may change within the day, an ex-day does not.
        now = now.plus(Duration.ofMinutes(50));
        calendar.load(day(TODAY));
        assertEquals(List.of("economic?dateFrom=2027-01-18", "earnings?dateFrom=2027-01-18"), asked);
    }

    @Test void daysAheadAreReadAgainAfterHalfADayAndExDaysAfterADay() {
        FinvizCalendar calendar = calendar();
        LocalDate ahead = LocalDate.of(2027, 1, 27);
        calendar.load(day(ahead, EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND));
        asked.clear();
        now = now.plus(Duration.ofHours(11));
        calendar.load(day(ahead, EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND));
        assertTrue(asked.isEmpty());
        now = now.plus(Duration.ofHours(2));
        calendar.load(day(ahead, EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND));
        assertEquals(List.of("earnings?dateFrom=2027-01-27"), asked);
        asked.clear();
        now = now.plus(Duration.ofHours(12));
        calendar.load(day(ahead, EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND));
        assertEquals(List.of("earnings?dateFrom=2027-01-27", "dividends?dateFrom=2027-01-27"), asked);
    }

    @Test void aDayGoneByIsNotReadAgainOnceItHasSettled() {
        FinvizCalendar calendar = calendar();
        LocalDate past = LocalDate.of(2027, 1, 12);
        calendar.load(day(past, EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND));
        assertEquals(2, asked.size());
        asked.clear();
        now = now.plus(Duration.ofDays(3));
        calendar.load(day(past, EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND));
        assertTrue(asked.isEmpty());
    }

    @Test void aLongSpanIsReadInPortionsNearestDaysFirst() {
        FinvizCalendar calendar = calendar();
        EventQuery span = EventQuery.between(TODAY, TODAY.plusDays(27));
        EventFeed first = calendar.load(span);
        assertEquals(FinvizCalendar.MAX_REQUESTS, asked.size());
        assertTrue(first.more());
        assertTrue(asked.contains("earnings?dateFrom=2027-01-18"));
        assertFalse(asked.contains("earnings?dateFrom=2027-02-12"));
        // Saturdays and Sundays list nothing and are never asked for.
        assertTrue(asked.stream().noneMatch(request -> request.contains("earnings?dateFrom=2027-01-23") || request.contains("dividends?dateFrom=2027-01-24")));
        Set<String> firstRun = Set.copyOf(asked);
        asked.clear();
        EventFeed second = calendar.load(span);
        assertFalse(asked.isEmpty());
        assertTrue(asked.stream().noneMatch(firstRun::contains));
        asked.clear();
        EventFeed third = calendar.load(span);
        assertFalse(second.more() && third.more());
        asked.clear();
        assertTrue(calendar.load(span).events().isEmpty());
        assertTrue(asked.isEmpty());
        // A Friday read to its end answers for the weekend after it.
        assertTrue(first.coverage().stream().anyMatch(entry -> entry.covers(EventKind.EARNINGS_RELEASE, LocalDate.of(2027, 1, 23))));
    }

    @Test void requestsOutsideTheWindowAreNotSent() {
        EventFeed feed = calendar().load(EventQuery.between(TODAY.minusDays(80), TODAY.minusDays(50)));
        assertTrue(asked.isEmpty());
        assertFalse(feed.warnings().isEmpty());
    }

    @Test void economicFiguresAreReadSixWeeksBackOnceAndCompaniesOneWeek() {
        FinvizCalendar calendar = calendar();
        EventQuery past = EventQuery.between(TODAY.minusDays(45), TODAY.minusDays(5));
        EventFeed figures = calendar.load(past.ofKinds(EnumSet.of(EventKind.ECONOMIC_RELEASE)));
        assertEquals(List.of("economic?dateFrom=2027-01-11", "economic?dateFrom=2027-01-04", "economic?dateFrom=2026-12-28", "economic?dateFrom=2026-12-21",
                "economic?dateFrom=2026-12-14", "economic?dateFrom=2026-12-07", "economic?dateFrom=2026-11-30"), asked);
        assertTrue(figures.warnings().isEmpty(), figures.warnings().toString());
        assertTrue(figures.coverage().stream().anyMatch(entry -> entry.covers(EventKind.ECONOMIC_RELEASE, TODAY.minusDays(40))));
        asked.clear();
        now = now.plus(Duration.ofDays(1));
        calendar.load(past.ofKinds(EnumSet.of(EventKind.ECONOMIC_RELEASE)));
        assertEquals(List.of("economic?dateFrom=2027-01-11"), asked, "only the last week can still change");
        asked.clear();
        EventFeed reports = calendar.load(past.ofKinds(EnumSet.of(EventKind.EARNINGS_RELEASE)));
        assertEquals(List.of("earnings?dateFrom=2027-01-13", "earnings?dateFrom=2027-01-12"), asked);
        assertTrue(reports.warnings().getFirst().contains("7 Tagen zurück"), reports.warnings().toString());
    }

    @Test void aRefusalStopsFurtherRequestsForHalfAnHour() {
        FinvizCalendar calendar = calendar();
        status = 429;
        assertThrows(IllegalStateException.class, () -> calendar.load(day(TODAY)));
        assertEquals(1, asked.size());
        status = 200;
        now = now.plus(Duration.ofMinutes(10));
        IllegalStateException waiting = assertThrows(IllegalStateException.class, () -> calendar.load(day(TODAY)));
        assertTrue(waiting.getMessage().contains("Minuten"));
        assertEquals(1, asked.size());
        now = now.plus(Duration.ofMinutes(21));
        assertEquals(3, calendar.load(day(TODAY)).events().size());
    }

    @Test void aFailureAfterTheFirstPagesKeepsWhatArrivedAndNamesTheProblem() {
        FinvizCalendar calendar = new FinvizCalendar(address -> {
            FinvizHttp.Response response = answer(address);
            return asked.size() >= 2 ? new FinvizHttp.Response(429, "") : response;
        }, clock, folder.resolve("fetches.properties"), pauses::add);
        EventFeed feed = calendar.load(day(TODAY));
        assertEquals(1, feed.events().size());
        assertFalse(feed.answered());
        assertTrue(feed.problem().contains("429"), feed.problem());
        assertEquals(1, feed.coverage().size());
    }

    @Test void aPageWithUnreadableRowsDoesNotClaimItsDayAsCovered() {
        FinvizCalendar calendar = new FinvizCalendar(address -> new FinvizHttp.Response(200,
                Pages.earnings(1, 1, Pages.report("TSTA", TODAY + "T16:30:00", false, "1.0", "null"), "{\"company\":\"Ohne Ticker\"}")),
                clock, folder.resolve("fetches.properties"), pauses::add);
        EventFeed feed = calendar.load(day(TODAY, EventKind.EARNINGS_RELEASE));
        assertEquals(1, feed.events().size());
        assertTrue(feed.coverage().isEmpty());
        assertTrue(feed.warnings().stream().anyMatch(warning -> warning.contains("nicht lesbar")), feed.warnings().toString());
    }

    @Test void aChangedPageLayoutFailsAndIsTriedAgainNextTime() {
        FinvizCalendar broken = new FinvizCalendar(address -> new FinvizHttp.Response(200, "<html>neu</html>"), clock, folder.resolve("fetches.properties"), pauses::add);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> broken.load(day(TODAY)));
        assertTrue(failure.getMessage().contains("Aufbau"));
        assertEquals(3, calendar().load(day(TODAY)).events().size());
    }

    @Test void whatWasReadIsRememberedAcrossARestart() {
        calendar().load(day(TODAY));
        asked.clear();
        now = now.plus(Duration.ofMinutes(5));
        calendar().load(day(TODAY));
        assertTrue(asked.isEmpty());
    }
}
