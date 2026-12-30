package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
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
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the calendar stays right and quick while sources are read again every day. Synthetic data only. */
class EventCalendarUpkeepTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final LocalDate DAY = LocalDate.of(2027, 1, 20);

    private Instant now = ZonedDateTime.of(2027, 1, 18, 12, 0, 0, 0, BERLIN).toInstant();
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return BERLIN; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };

    /** Keeps what was saved and counts how often. */
    private static final class Shelf implements EventStore {
        private Data kept = Data.empty();
        private int saves;

        @Override public Data load() {
            return kept;
        }

        @Override public void save(Data data) {
            kept = data;
            saves++;
        }
    }

    private MarketEvent report(String symbol, LocalDate day, long marketCap, EventDetails details) {
        return MarketEvent.earnings(EventSubject.company(symbol, "", symbol + " Corp").withMarketCap(BigDecimal.valueOf(marketCap), "USD"),
                EventTiming.us(day, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, EventSource.of("Finviz", now)).withDetails(details);
    }

    private MarketEvent dated(EventKind kind, String country, String title, LocalDate day) {
        return MarketEvent.of(kind, EventSubject.country(country), EventTiming.at(day, LocalTime.of(9, 30), MarketSession.NEW_YORK),
                EventStatus.CONFIRMED, EventSource.of("Finviz", now)).withDetails(new EventDetails.Economic(title, null, null, null));
    }

    @Test void aNewMarketValueIsKeptWithoutCountingAsAnObservation() {
        Shelf shelf = new Shelf();
        EventCalendar calendar = new EventCalendar(clock, shelf);
        calendar.record(List.of(report("DMU", DAY, 100, EventDetails.NONE)));
        List<List<EventChange>> heard = new ArrayList<>();
        calendar.onChange(heard::add);

        now = now.plus(Duration.ofDays(1));
        calendar.record(List.of(report("DMU", DAY, 120, EventDetails.NONE)));

        CalendarEntry entry = calendar.all().getFirst();
        assertEquals(BigDecimal.valueOf(120), entry.subject().marketCap());
        assertEquals(1, shelf.kept.observations().size(), "the journal must not grow by the daily market value");
        assertEquals(BigDecimal.valueOf(120), shelf.kept.observations().getFirst().subject().marketCap());
        assertTrue(heard.isEmpty(), "a market value is no news about the date");
    }

    @Test void readingTheSamePageAgainWritesNothing() {
        Shelf shelf = new Shelf();
        EventCalendar calendar = new EventCalendar(clock, shelf);
        calendar.record(List.of(report("DMU", DAY, 100, EventDetails.NONE)));
        int saves = shelf.saves;
        now = now.plus(Duration.ofHours(12));
        calendar.record(List.of(report("DMU", DAY, 100, EventDetails.NONE)));
        assertEquals(saves, shelf.saves);
    }

    @Test void theResultOfAReportIsToldAlthoughItsDateStays() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report("DMU", DAY, 100, new EventDetails.Earnings(new BigDecimal("1.40"), null, null, null, "USD"))));
        List<List<EventChange>> heard = new ArrayList<>();
        calendar.onChange(heard::add);

        now = now.plus(Duration.ofDays(3));
        calendar.record(List.of(report("DMU", DAY, 100, new EventDetails.Earnings(new BigDecimal("1.40"), new BigDecimal("1.52"), null, null, "USD"))));

        assertEquals(List.of(List.of()), heard, "readers look again, no date has changed");
        assertEquals(new BigDecimal("1.52"), ((EventDetails.Earnings) calendar.all().getFirst().details()).epsActual());
    }

    @Test void aSpeechItsSourceNoLongerListsLeavesTheCalendar() {
        EventCalendar calendar = new EventCalendar(clock);
        LocalDate monday = LocalDate.of(2027, 1, 18);
        EventCoverage week = new EventCoverage("Finviz", Set.of(EventKind.ECONOMIC_RELEASE), monday, monday.plusDays(6), now);
        calendar.record(List.of(dated(EventKind.ECONOMIC_RELEASE, "USA", "Fed Demo Speech", DAY),
                dated(EventKind.ECONOMIC_RELEASE, "USA", "CPI", DAY.plusDays(1))), List.of(week));
        assertEquals(2, calendar.all().size());

        now = now.plus(Duration.ofHours(12));
        EventCoverage again = new EventCoverage("Finviz", Set.of(EventKind.ECONOMIC_RELEASE), monday, monday.plusDays(6), now);
        List<List<EventChange>> heard = new ArrayList<>();
        calendar.onChange(heard::add);
        calendar.record(List.of(dated(EventKind.ECONOMIC_RELEASE, "USA", "CPI", DAY.plusDays(1)),
                dated(EventKind.ECONOMIC_RELEASE, "USA", "Fed Demo Speech", DAY.plusDays(2))), List.of(again));

        assertEquals(List.of(DAY.plusDays(1), DAY.plusDays(2)), calendar.all().stream().map(entry -> entry.timing().date()).toList());
        assertEquals(1, heard.size());
    }

    @Test void aDateTakenBackReturnsWithTheNextListing() {
        EventCalendar calendar = new EventCalendar(clock);
        LocalDate monday = LocalDate.of(2027, 1, 18);
        MarketEvent speech = dated(EventKind.ECONOMIC_RELEASE, "USA", "Fed Demo Speech", DAY);
        calendar.record(List.of(speech), List.of());
        now = now.plus(Duration.ofHours(12));
        calendar.record(List.of(), List.of(new EventCoverage("Finviz", Set.of(EventKind.ECONOMIC_RELEASE), monday, monday.plusDays(6), now)));
        assertTrue(calendar.all().isEmpty());
        now = now.plus(Duration.ofHours(12));
        calendar.record(List.of(dated(EventKind.ECONOMIC_RELEASE, "USA", "Fed Demo Speech", DAY)));
        assertEquals(1, calendar.all().size());
        assertEquals(EventStatus.CONFIRMED, calendar.all().getFirst().status());
    }

    @Test void whatAnotherSourceStillNamesStays() {
        EventCalendar calendar = new EventCalendar(clock);
        LocalDate monday = LocalDate.of(2027, 1, 18);
        MarketEvent decision = dated(EventKind.CENTRAL_BANK, "USA", "Zinsentscheid der Fed", DAY);
        calendar.record(List.of(decision, new MarketEvent(decision.kind(), decision.subject(), decision.timing(), EventStatus.CONFIRMED,
                EventSource.of("Federal Reserve", now), "", decision.details())));
        now = now.plus(Duration.ofHours(12));
        calendar.record(List.of(), List.of(new EventCoverage("Finviz", Set.of(EventKind.CENTRAL_BANK), monday, monday.plusDays(6), now)));
        assertEquals("Federal Reserve", calendar.all().getFirst().source().name());
        assertEquals("", calendar.all().getFirst().conflict());
    }

    @Test void twoPoliticalDatesOfOneCountryAreTwoDates() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(dated(EventKind.POLITICS, "USA", "Frist für Demozölle", DAY), dated(EventKind.POLITICS, "USA", "Demogipfel", DAY),
                dated(EventKind.POLITICS, "USA", "Demogipfel", DAY.plusDays(30)), dated(EventKind.EXPIRY, "USA", "Verfallstag", DAY)));
        assertEquals(4, calendar.all().size());
    }

    @Test void dividendsLeaveSoonerThanReports() {
        Shelf shelf = new Shelf();
        LocalDate old = LocalDate.of(2026, 8, 3);
        MarketEvent dividend = MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.ofSymbol("DMU"), EventTiming.us(old, MarketPhase.UNKNOWN),
                EventStatus.CONFIRMED, EventSource.of("Finviz", now));
        new EventCalendar(clock, shelf).record(List.of(report("DMU", old, 100, EventDetails.NONE), dividend));
        assertEquals(List.of(EventKind.EARNINGS_RELEASE), new EventCalendar(clock, shelf).all().stream().map(CalendarEntry::kind).toList());
    }

    @Test void aCompanyThatGainedItsIsinIsFoundByBoth() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report("DMU", DAY, 100, EventDetails.NONE)));
        calendar.record(List.of(MarketEvent.earnings(EventSubject.company("DMU", "XX0000000017", "Demo US Corp"),
                EventTiming.us(DAY, MarketPhase.UNKNOWN), EventStatus.UNKNOWN, EventSource.of("Import", now))));
        calendar.record(List.of(MarketEvent.earnings(EventSubject.ofIsin("XX0000000017"),
                EventTiming.us(DAY.plusDays(1), MarketPhase.UNKNOWN), EventStatus.UNKNOWN, EventSource.of("comdirect", now))));
        assertEquals(1, calendar.all().size(), "one report, however a source names the company");
        assertEquals(3, calendar.all().getFirst().sources().size());
    }

    @Test void aYearOfReportsIsJoinedAtOnce() {
        List<MarketEvent> events = new ArrayList<>();
        for (int company = 0; company < 4_000; company++) {
            for (int quarter = 0; quarter < 4; quarter++) {
                events.add(report("D" + company, DAY.minusDays(91L * quarter + company % 60), 1_000_000L * company, EventDetails.NONE));
            }
        }
        assertTimeout(Duration.ofSeconds(5), () -> {
            EventCalendar calendar = new EventCalendar(clock);
            calendar.record(events);
            calendar.record(events);
            assertEquals(16_000, calendar.all().size());
            for (int asked = 0; asked < 4_000; asked++) assertTrue(calendar.earnings("D" + asked).last().isPresent());
        });
    }
}
