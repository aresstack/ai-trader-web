package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The next report of a company no source names. Invented companies in the rhythm of real ones. */
class ReportForecastTest {
    private static final EventSubject COMPANY = EventSubject.company("DMU", "US000DEMO019", "Demo US Corp");
    private static final EventSource FINVIZ = EventSource.of("Finviz", Instant.parse("2026-12-30T08:00:00Z"));
    /** The end of January 2027 is next. */
    private static final List<LocalDate> QUARTERS = Stream.of("2025-10-30", "2026-01-29", "2026-04-30", "2026-07-30", "2026-10-29").map(LocalDate::parse).toList();

    private Instant now = Instant.parse("2026-12-30T10:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return GermanMoment.ZONE; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    };
    private final EventCalendar calendar = new EventCalendar(clock);
    private final Map<String, List<LocalDate>> published = new HashMap<>(Map.of("DMU", QUARTERS));
    private final Set<String> broken = new java.util.HashSet<>();
    private final List<String> asked = new ArrayList<>();
    private final Map<String, ReportForecast.Published> kept = new HashMap<>();
    private final AtomicInteger told = new AtomicInteger();
    private final ReportForecast forecast = forecast();

    private ReportForecast forecast() {
        ReportDays directory = (symbol, most) -> {
            asked.add(symbol);
            if (broken.contains(symbol)) throw new IllegalStateException("not now");
            return published.getOrDefault(symbol, List.of()).stream().sorted(java.util.Comparator.reverseOrder()).limit(most)
                    .map(day -> new ReportDays.ReportDay(ZonedDateTime.of(day, LocalTime.of(16, 5), MarketSession.NEW_YORK).toInstant(), "8-K", "")).toList();
        };
        ReportForecast made = new ReportForecast(calendar, () -> directory, new ReportForecast.Store() {
            @Override public Map<String, ReportForecast.Published> load() { return Map.copyOf(kept); }
            @Override public void save(Map<String, ReportForecast.Published> companies) {
                kept.clear();
                kept.putAll(companies);
            }
        }, Runnable::run);
        made.onChange(told::incrementAndGet);
        return made;
    }

    private LocalDate next() {
        return forecast.next(COMPANY).map(entry -> entry.timing().date()).orElse(null);
    }

    private static MarketEvent report(LocalDate day, EventStatus status) {
        return MarketEvent.earnings(COMPANY, EventTiming.us(day, MarketPhase.AFTER_CLOSE), status, FINVIZ);
    }

    @Test void theNextReportFollowsFromTheFormerOnes() {
        assertTrue(forecast.next(COMPANY).isEmpty(), "nothing is known yet, and asking takes no time");
        assertTrue(asked.isEmpty());

        forecast.look(List.of(COMPANY), 100);

        CalendarEntry entry = forecast.next(COMPANY).orElseThrow();
        assertEquals(LocalDate.of(2027, 1, 28), entry.timing().date());
        assertEquals(EventStatus.ESTIMATED, entry.status());
        assertTrue(ReportForecast.made(entry));
        assertEquals("29. Januar", ReportForecast.yearBefore(entry));
        assertEquals(entry, forecast.next(COMPANY).orElseThrow(), "the same estimate is the same entry, whenever it is asked for");
        assertEquals(1, told.get());
        assertTrue(calendar.all().isEmpty(), "an estimate is no knowledge of the calendar");
    }

    @Test void whatASourceNamesWins() {
        forecast.look(List.of(COMPANY), 100);
        calendar.record(List.of(report(LocalDate.of(2027, 2, 9), EventStatus.CONFIRMED)));
        assertEquals(null, next(), "the company reports later this time");

        ReportForecast other = forecast();
        other.look(List.of(EventSubject.ofSymbol("DMU")), 100);
        assertEquals(1, asked.size(), "nobody needs to be asked about a company whose next report is known");
    }

    @Test void aReportNamedForSpringLeavesTheOneOfWinterOpen() {
        forecast.look(List.of(COMPANY), 100);
        calendar.record(List.of(report(LocalDate.of(2027, 4, 29), EventStatus.CONFIRMED)));
        assertEquals(LocalDate.of(2027, 1, 28), next());
    }

    @Test void aLateReportCanComeAnyDay() {
        forecast.look(List.of(COMPANY), 100);
        now = Instant.parse("2027-02-02T10:00:00Z");
        CalendarEntry late = forecast.next(COMPANY).orElseThrow();
        assertEquals(LocalDate.of(2027, 2, 2), late.timing().date());
        assertEquals(LocalDate.of(2027, 1, 28), late.firstKnown().date(), "so that whoever has told it does not tell it again tomorrow");
        assertFalse(late.rescheduled());

        // A day a source guessed and that passed without figures was no report; the figures themselves are one.
        calendar.record(List.of(report(LocalDate.of(2027, 2, 1), EventStatus.ESTIMATED)));
        assertEquals(LocalDate.of(2027, 2, 2), next());
        calendar.record(List.of(report(LocalDate.of(2027, 2, 1), EventStatus.CONFIRMED).withDetails(new EventDetails.Earnings(null, BigDecimal.ONE, null, null, "USD"))));
        assertEquals(LocalDate.of(2027, 4, 29), next());
    }

    @Test void theDirectoryIsAskedRarely() {
        EventSubject abroad = EventSubject.company("DMF", "", "Demo Foreign plc"), german = EventSubject.company("", "DE000DEMO109", "Demo Software SE");
        List<EventSubject> own = List.of(COMPANY, abroad, german);
        forecast.look(own, 100);
        assertEquals(List.of("DMU", "DMF"), asked, "without a ticker there is nothing to ask by");

        forecast.look(own, 100);
        now = Instant.parse("2027-01-17T10:00:00Z");
        // A new start of the program knows what the last one has read.
        ReportForecast later = forecast();
        assertEquals(LocalDate.of(2027, 1, 28), later.next(COMPANY).orElseThrow().timing().date());
        later.look(own, 100);
        assertEquals(2, asked.size(), "between two reports there is nothing new");

        now = Instant.parse("2027-01-18T10:00:00Z");
        later.look(own, 100);
        assertEquals(List.of("DMU", "DMF", "DMU"), asked, "ten days before it the report may come");
        now = now.plus(Duration.ofHours(23));
        later.look(own, 100);
        assertEquals(3, asked.size());

        now = Instant.parse("2027-01-28T08:00:00Z");
        later.look(own, 100);
        now = now.plus(Duration.ofHours(5));
        later.look(own, 100);
        assertEquals(4, asked.size());
        now = now.plus(Duration.ofHours(2));
        later.look(own, 100);
        assertEquals(List.of("DMU", "DMU"), asked.subList(3, asked.size()), "on the day itself it may be out any hour");

        now = Instant.parse("2027-01-30T10:00:00Z");
        later.look(own, 100);
        assertEquals(List.of("DMU", "DMF"), asked.subList(5, asked.size()), "whoever is unknown there rests for a month");
    }

    @Test void manyCompaniesHaveTheirTurnOneAfterTheOther() {
        List<EventSubject> many = IntStream.range(0, 5).mapToObj(number -> EventSubject.ofSymbol("BIG" + number)).toList();
        for (int round = 1; round <= 4; round++) {
            forecast.look(many, 2);
            assertEquals(many.stream().map(EventSubject::symbol).limit(2L * round).toList(), asked);
        }
    }

    /** What Finviz does: a quarter after the last report, although the figures of a year take longer. */
    private MarketEvent guess(LocalDate day) {
        return MarketEvent.earnings(COMPANY, EventTiming.us(day, MarketPhase.UNKNOWN), EventStatus.ESTIMATED, EventSource.of("Finviz", now))
                .withDetails(new EventDetails.Earnings(new BigDecimal("1.10"), null, null, null, "USD"));
    }

    private CalendarEntry shown() {
        return calendar.earnings("DMU").next().orElseThrow();
    }

    @Test void theGuessOfASourceGivesWayToTheEstimate() {
        calendar.setForecast(forecast::better);
        calendar.record(List.of(guess(LocalDate.of(2027, 1, 14))));
        CalendarEntry before = shown();
        assertEquals(LocalDate.of(2027, 1, 14), before.timing().date());
        assertFalse(ReportForecast.made(before));

        forecast.look(List.of(COMPANY), 1);

        CalendarEntry entry = shown();
        assertEquals(LocalDate.of(2027, 1, 28), entry.timing().date());
        assertEquals(before.id(), entry.id(), "the same report");
        assertTrue(ReportForecast.made(entry));
        assertEquals("29. Januar", ReportForecast.yearBefore(entry));
        assertEquals(before.details(), entry.details(), "what is expected of it stays");
        assertEquals(List.of(ReportForecast.SOURCE, "Finviz"), entry.sources().stream().map(EventSource::name).toList());
        assertFalse(entry.rescheduled());
        assertEquals(null, next(), "the calendar has it, so it is not told twice");
        assertTrue(calendar.entries(EventQuery.day(LocalDate.of(2027, 1, 14))).isEmpty());
        assertEquals(List.of(entry), calendar.entries(EventQuery.day(LocalDate.of(2027, 1, 28))));

        // The company names the day itself, and that counts whatever happened in other years.
        now = now.plus(Duration.ofDays(5));
        calendar.record(List.of(MarketEvent.earnings(COMPANY, EventTiming.us(LocalDate.of(2027, 2, 2), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, EventSource.of("Finviz", now))));
        assertEquals(LocalDate.of(2027, 2, 2), shown().timing().date());
        assertEquals("Finviz", shown().source().name());
        assertFalse(shown().rescheduled(), "nobody had announced another day");
    }

    @Test void aGuessThatPassedIsStillToCome() {
        calendar.setForecast(forecast::better);
        forecast.look(List.of(COMPANY), 1);
        calendar.record(List.of(guess(LocalDate.of(2027, 1, 14))));
        now = Instant.parse("2027-01-20T10:00:00Z");
        assertEquals(LocalDate.of(2027, 1, 28), shown().timing().date());
    }

    @Test void theYearBeforeIsNoGuideForAReportThatIsLateOrWasPostponed() {
        calendar.setForecast(forecast::better);
        forecast.look(List.of(COMPANY), 1);
        now = Instant.parse("2027-02-02T10:00:00Z");
        calendar.record(List.of(guess(LocalDate.of(2027, 2, 10))));
        assertEquals(LocalDate.of(2027, 2, 10), shown().timing().date(), "later than every year, so it can come on any day");

        now = Instant.parse("2027-01-10T10:00:00Z");
        EventCalendar other = new EventCalendar(clock);
        other.setForecast(new ReportForecast(other, () -> null, new ReportForecast.Store() {
            @Override public Map<String, ReportForecast.Published> load() { return Map.copyOf(kept); }
            @Override public void save(Map<String, ReportForecast.Published> companies) { }
        }, Runnable::run)::better);
        other.record(List.of(MarketEvent.earnings(COMPANY, EventTiming.us(LocalDate.of(2027, 1, 28), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, EventSource.of("Finviz", now))));
        now = now.plus(Duration.ofDays(1));
        other.record(List.of(guess(LocalDate.of(2027, 2, 9))));
        CalendarEntry postponed = other.earnings("DMU").next().orElseThrow();
        assertEquals(LocalDate.of(2027, 2, 9), postponed.timing().date());
        assertTrue(postponed.rescheduled());
        assertEquals(LocalDate.of(2027, 1, 28), postponed.previous().date());
    }

    @Test void oneCompanyInTroubleDoesNotKeepTheOthers() {
        List<EventSubject> own = new ArrayList<>(IntStream.range(0, 5).mapToObj(number -> EventSubject.ofSymbol("BAD" + number)).toList());
        own.forEach(company -> broken.add(company.symbol()));
        own.add(COMPANY);
        forecast.look(own, 100);
        assertEquals(List.of("BAD0", "BAD1", "BAD2"), asked, "three in a row: the directory cannot be reached");

        forecast.look(own, 100);
        assertEquals(List.of("BAD3", "BAD4", "DMU"), asked.subList(3, 6));
        assertEquals(LocalDate.of(2027, 1, 28), next());
        forecast.look(own, 100);
        assertEquals(6, asked.size());
        now = now.plus(Duration.ofHours(2));
        forecast.look(own, 100);
        assertEquals(9, asked.size(), "what failed is tried again later");
    }

    @Test void whoeverReadsTheHistoryTeachesTheForecast() {
        List<ReportDays.ReportDay> few = forecast.past("DMU", 2);
        assertEquals(2, few.size());
        assertEquals(LocalDate.of(2027, 1, 28), next(), "all the days are kept, however few were asked for");
        assertEquals(1, told.get());
        forecast.past("DMU", 2);
        assertEquals(1, told.get(), "nothing new");
    }

    @Test void theCalendarsOwnPastCountsForCompaniesNobodyElseKnows() {
        EventSubject german = EventSubject.company("", "DE000DEMO109", "Demo Software SE");
        for (String day : List.of("2026-02-25", "2026-05-07", "2026-08-06", "2026-11-05")) {
            calendar.record(List.of(MarketEvent.earnings(german, EventTiming.on(LocalDate.parse(day), MarketPhase.UNKNOWN, GermanMoment.ZONE), EventStatus.CONFIRMED, EventSource.of("comdirect", now))));
        }
        CalendarEntry entry = forecast.next(german).orElseThrow();
        assertEquals(LocalDate.of(2027, 2, 24), entry.timing().date());
        assertEquals(MarketSession.BERLIN, entry.timing().marketZone());
    }
}
