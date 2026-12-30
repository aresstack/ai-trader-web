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
import java.util.Comparator;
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
    /** Companies that report on each day of the invented site. */
    private int reports = 1;
    @TempDir Path folder;

    private FinvizHttp.Response answer(URI address) {
        String text = address.toString();
        asked.add(text.substring("https://finviz.com/calendar/".length()));
        if (status != 200) return new FinvizHttp.Response(status, "");
        String day = text.replaceAll(".*dateFrom=([0-9-]+).*", "$1");
        String order = text.contains("&sort=") ? text.replaceAll(".*&sort=", "") : "";
        if (text.contains("/earnings")) {
            return new FinvizHttp.Response(200, Pages.earnings(reports, companies(order).stream().limit(50)
                    .map(company -> Pages.report(company.ticker(), day + "T16:30:00", false, "1.0", "null")).toArray(String[]::new)));
        }
        if (text.contains("/dividends")) {
            return new FinvizHttp.Response(200, Pages.dividends(1, Pages.exDay("TSTD", day, "0.25", "null")));
        }
        return new FinvizHttp.Response(200, Pages.economic(List.of(Pages.release("Testindex", day + "T08:30:00", "Dec", null, "2.9%", "3.0%", false))));
    }

    private record Company(String ticker, int size, int profit, int sales) {
    }

    /** As the real site does it: all companies of the day in the order asked for, by whatever column. */
    private List<Company> companies(String order) {
        List<Company> all = new ArrayList<>();
        // Each column in an order of its own that has nothing to do with the others.
        for (int number = 1; number <= reports; number++) {
            all.add(new Company("T%04d".formatted(number), number * 7919 % 10007, number * 104729 % 10009, number * 3571 % 10037));
        }
        Comparator<Company> column = switch (order.replace("-", "")) {
            case "marketCap" -> Comparator.comparingInt(Company::size);
            case "epsEstimate" -> Comparator.comparingInt(Company::profit);
            case "salesEstimate" -> Comparator.comparingInt(Company::sales);
            case "ticker" -> Comparator.comparing(Company::ticker);
            default -> throw new AssertionError("the site does not know the order " + order);
        };
        return all.stream().sorted(order.startsWith("-") ? column.reversed() : column).toList();
    }

    private static String asked(String day, String order) {
        return "earnings?dateFrom=" + day + "&sort=" + order;
    }

    private FinvizCalendar calendar() {
        return new FinvizCalendar(this::answer, clock, folder.resolve("fetches.properties"), pauses::add);
    }

    private static EventQuery day(LocalDate day, EventKind... kinds) {
        return EventQuery.day(day).ofKinds(kinds.length == 0 ? null : EnumSet.copyOf(List.of(kinds)));
    }

    @Test void oneDayIsReadWithOneRequestPerCalendarAndAPauseBetween() {
        EventFeed feed = calendar().load(day(TODAY));
        assertEquals(List.of("economic?dateFrom=2027-01-18", "earnings?dateFrom=2027-01-18&sort=-marketCap", "dividends?dateFrom=2027-01-18&sort=ticker"), asked);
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
        assertEquals(List.of("earnings?dateFrom=2027-01-18&sort=-marketCap"), asked);
    }

    @Test void aCrowdedDayIsReadInSeveralOrdersUntilEveryCompanyHasBeenSeen() {
        reports = 90;
        EventFeed feed = calendar().load(day(TODAY, EventKind.EARNINGS_RELEASE));
        assertEquals(List.of(asked("2027-01-18", "-marketCap"), asked("2027-01-18", "marketCap")), asked);
        assertEquals(90, feed.events().stream().map(event -> event.subject().symbol()).distinct().count());
        assertEquals(90, feed.events().size(), "nobody is told twice");
        assertTrue(feed.coverage().stream().anyMatch(entry -> entry.covers(EventKind.EARNINGS_RELEASE, TODAY)));
        assertTrue(feed.warnings().isEmpty(), feed.warnings().toString());
    }

    @Test void theLargeCompaniesOfAllDaysComeBeforeTheRestOfAny() {
        reports = 80;
        calendar().load(EventQuery.between(TODAY, TODAY.plusDays(1)).ofKinds(EnumSet.of(EventKind.EARNINGS_RELEASE)));
        assertEquals(List.of(asked("2027-01-18", "-marketCap"), asked("2027-01-19", "-marketCap"), asked("2027-01-18", "marketCap"), asked("2027-01-19", "marketCap")), asked);
    }

    @Test void aDayWithMoreCompaniesThanAreShownInAnyOrderIsNotClaimedAsCovered() {
        reports = 900;
        EventFeed feed = calendar().load(day(TODAY, EventKind.EARNINGS_RELEASE));
        assertEquals(8, asked.size(), asked.toString());
        assertEquals(8, Set.copyOf(asked).size());
        Set<String> largest = companies("-marketCap").stream().limit(50).map(Company::ticker).collect(java.util.stream.Collectors.toSet());
        assertTrue(feed.events().stream().map(event -> event.subject().symbol()).toList().containsAll(largest));
        assertTrue(feed.events().size() > 250 && feed.events().size() < 900, "found " + feed.events().size());
        assertTrue(feed.coverage().isEmpty());
        assertTrue(feed.gaps().stream().anyMatch(entry -> entry.covers(EventKind.EARNINGS_RELEASE, TODAY)), "what was claimed before no longer holds");
        assertTrue(feed.warnings().stream().anyMatch(warning -> warning.contains("kleinere Firmen")), feed.warnings().toString());
        assertFalse(feed.more(), "asking again would show the same rows");
    }

    @Test void whatDoesNotFitIntoOneRunGoesOnInTheNextWhereItStopped() {
        reports = 100;
        EventQuery weeks = EventQuery.between(TODAY, TODAY.plusDays(18)).ofKinds(EnumSet.of(EventKind.EARNINGS_RELEASE));
        EventFeed first = calendar().load(weeks);
        assertEquals(FinvizCalendar.MAX_REQUESTS, asked.size());
        assertTrue(first.more());
        now = now.plusSeconds(90);
        // The program was closed in between.
        EventFeed second = calendar().load(weeks);
        assertFalse(second.more());
        assertEquals(30, asked.size());
        assertEquals(30, Set.copyOf(asked).size(), "nothing was asked for twice");
        assertEquals(15, first.coverage().size() + second.coverage().size());
        assertTrue(second.coverage().stream().anyMatch(entry -> entry.covers(EventKind.EARNINGS_RELEASE, LocalDate.of(2027, 2, 5))));
    }

    @Test void theRestOfACrowdedDayIsLookedAtLessOftenThanItsLargeCompanies() {
        reports = 90;
        FinvizCalendar calendar = calendar();
        calendar.load(day(TODAY, EventKind.EARNINGS_RELEASE));
        for (int hour = 1; hour <= 2; hour++) {
            asked.clear();
            now = now.plus(Duration.ofMinutes(61));
            EventFeed feed = calendar.load(day(TODAY, EventKind.EARNINGS_RELEASE));
            assertEquals(List.of(asked("2027-01-18", "-marketCap")), asked);
            assertTrue(feed.gaps().isEmpty(), "the day was read to its end not long ago");
        }
        asked.clear();
        now = now.plus(Duration.ofMinutes(61));
        calendar.load(day(TODAY, EventKind.EARNINGS_RELEASE));
        assertEquals(List.of(asked("2027-01-18", "-marketCap"), asked("2027-01-18", "marketCap")), asked);
    }

    /** The version before noted page numbers and took fifty companies of a crowded day for all of them. */
    @Test void whatAnEarlierVersionNotedDoesNotKeepADayFromBeingRead() throws Exception {
        reports = 60;
        java.nio.file.Files.writeString(folder.resolve("fetches.properties"), "earnings|2027-01-18|1=" + now.toEpochMilli() + "\nearnings|2027-01-18|pages=2\n");
        EventFeed feed = calendar().load(day(TODAY, EventKind.EARNINGS_RELEASE));
        assertEquals(60, feed.events().size());
        assertFalse(java.nio.file.Files.readString(folder.resolve("fetches.properties")).contains("pages"));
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
        assertEquals(List.of("economic?dateFrom=2027-01-18", "earnings?dateFrom=2027-01-18&sort=-marketCap"), asked);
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
        assertEquals(List.of("earnings?dateFrom=2027-01-27&sort=-marketCap"), asked);
        asked.clear();
        now = now.plus(Duration.ofHours(12));
        calendar.load(day(ahead, EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND));
        assertEquals(List.of("earnings?dateFrom=2027-01-27&sort=-marketCap", "dividends?dateFrom=2027-01-27&sort=ticker"), asked);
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
        assertTrue(asked.contains("earnings?dateFrom=2027-01-18&sort=-marketCap"));
        assertFalse(asked.contains("earnings?dateFrom=2027-02-12&sort=-marketCap"));
        // Saturdays and Sundays list nothing and are never asked for.
        assertTrue(asked.stream().noneMatch(request -> request.contains("earnings?dateFrom=2027-01-23&sort=-marketCap") || request.contains("dividends?dateFrom=2027-01-24&sort=ticker")));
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
        assertEquals(List.of("earnings?dateFrom=2027-01-13&sort=-marketCap", "earnings?dateFrom=2027-01-12&sort=-marketCap"), asked);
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
                Pages.earnings(2, Pages.report("TSTA", TODAY + "T16:30:00", false, "1.0", "null"), "{\"company\":\"Ohne Ticker\"}")),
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
