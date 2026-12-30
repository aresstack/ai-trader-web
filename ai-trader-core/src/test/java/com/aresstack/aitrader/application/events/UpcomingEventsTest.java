package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.Instrument;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The warning before figures, as an order, a plan or an idea asks for it. Synthetic securities only. */
class UpcomingEventsTest {
    private static final Instant NOW = Instant.parse("2027-01-11T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 11);
    private static final LocalDate THURSDAY = LocalDate.of(2027, 1, 14);
    private static final EventSource FINVIZ = EventSource.of("Finviz", NOW);
    private static final Instrument SHARE = new Instrument("US000DEMO019", "Demo US Corp", "", "USD", "US000DEMO019", "", BigDecimal.ONE, List.of(), "DMU", "Aktie");
    private static final Instrument WARRANT = new Instrument("DE000DEMO125", "Optionsschein auf Demo US", "", "EUR", "DE000DEMO125", "DEMO12", BigDecimal.ONE, List.of(), "", "Optionsschein");

    private final EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));

    private static class Links implements InstrumentLinks {
        Runnable listener = () -> { };
        boolean resolved;

        @Override public Link of(Instrument instrument) {
            if (instrument != WARRANT) return InstrumentLinks.direct().of(instrument);
            return resolved ? new Link(Set.of("DMU"), LocalDate.of(2027, 1, 15), true, true) : new Link(Set.of(), null, true, false);
        }

        @Override public AutoCloseable onChange(Runnable changed) {
            listener = changed;
            return () -> listener = () -> { };
        }
    }

    private MarketEvent report(LocalDate day, EventStatus status) {
        return MarketEvent.earnings(EventSubject.company("DMU", "US000DEMO019", "Demo US Corp"), EventTiming.us(day, MarketPhase.AFTER_CLOSE), status, FINVIZ);
    }

    @Test void aReportInsideTheHoldingTimeIsSaidInOneSentence() {
        calendar.record(List.of(report(THURSDAY, EventStatus.CONFIRMED),
                MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.company("DMU", "US000DEMO019", "Demo US Corp"), EventTiming.us(THURSDAY.plusDays(5), MarketPhase.UNKNOWN), EventStatus.CONFIRMED, FINVIZ)
                        .withDetails(new EventDetails.Dividend(new BigDecimal("0.25"), "USD"))));
        UpcomingEvents events = new CalendarUpcomingEvents(calendar, null, null);

        List<UpcomingEvent> found = events.between(SHARE, TODAY, TODAY.plusDays(14));

        assertEquals(List.of(UpcomingEvent.Type.REPORT, UpcomingEvent.Type.EX_DIVIDEND), found.stream().map(UpcomingEvent::type).toList());
        assertEquals("Quartalszahlen am Donnerstag, 14. Januar, nach Börsenschluss (ab 22:00 Uhr).", found.getFirst().sentence());
        assertEquals("Ex-Tag am Dienstag, 19. Januar: 0,25 $ je Aktie. Der Kurs fällt dann meist um diesen Betrag.", found.get(1).sentence());
        assertEquals(1, events.warnings(SHARE, TODAY, TODAY.plusDays(14)).size());
        assertTrue(events.between(SHARE, TODAY, TODAY.plusDays(2)).isEmpty());
        assertEquals(THURSDAY, events.nextReport(SHARE).orElseThrow().day());
    }

    @Test void aSplitInsideTheHoldingTimeIsWorthAWarning() {
        calendar.record(List.of(MarketEvent.of(EventKind.STOCK_SPLIT, EventSubject.company("DMU", "US000DEMO019", "Demo US Corp"),
                EventTiming.on(THURSDAY, MarketPhase.UNKNOWN, GermanMoment.ZONE).withRawText("Aktiensplit 5:1"), EventStatus.CONFIRMED, FINVIZ)));
        Links links = new Links();
        links.resolved = true;
        UpcomingEvents events = new CalendarUpcomingEvents(calendar, links, null);

        UpcomingEvent share = events.warnings(SHARE, TODAY, THURSDAY).getFirst(), warrant = events.warnings(WARRANT, TODAY, THURSDAY).getFirst();

        assertEquals(UpcomingEvent.Type.CAPITAL, share.type());
        assertTrue(share.sentence().startsWith("Aktiensplit 5:1 am Donnerstag, 14. Januar. Aus einer Aktie werden mehrere"), share.sentence());
        assertEquals("Aktiensplit 5:1 am Donnerstag, 14. Januar. " + CapitalStep.PRODUCTS, warrant.sentence());
        assertTrue(events.warnings(SHARE, TODAY, THURSDAY.minusDays(1)).isEmpty());
    }

    @Test void aDerivativeWarnsOfTheUnderlyingsReportAndOfItsOwnEnd() {
        calendar.record(List.of(report(TODAY.plusDays(1), EventStatus.ESTIMATED)));
        Links links = new Links();
        CalendarUpcomingEvents events = new CalendarUpcomingEvents(calendar, links, null);
        AtomicInteger heard = new AtomicInteger();
        events.onChange(heard::incrementAndGet);
        assertTrue(events.between(WARRANT, TODAY, TODAY.plusDays(14)).isEmpty(), "nothing is known before the underlying is");

        links.resolved = true;
        links.listener.run();

        assertEquals(1, heard.get());
        List<UpcomingEvent> found = events.warnings(WARRANT, TODAY, TODAY.plusDays(14));
        assertEquals(List.of(UpcomingEvent.Type.REPORT, UpcomingEvent.Type.EXPIRY), found.stream().map(UpcomingEvent::type).toList());
        assertEquals("Quartalszahlen von Demo US voraussichtlich morgen, der Tag ist noch nicht bestätigt.", found.getFirst().sentence());
        assertTrue(found.getFirst().estimated());
        assertTrue(found.get(1).sentence().startsWith("Der Schein läuft am Freitag, 15. Januar aus."), found.get(1).sentence());
    }

    @Test void noReportFoundIsNoAllClearWhereNobodyLooked() {
        UpcomingEvents events = new CalendarUpcomingEvents(calendar, null, null);
        assertFalse(events.reportsKnown(SHARE, TODAY.plusDays(5)));

        calendar.record(List.of(), List.of(new EventCoverage("Finviz", Set.of(EventKind.EARNINGS_RELEASE), TODAY, TODAY.plusDays(6), NOW)));

        assertTrue(events.reportsKnown(SHARE, TODAY.plusDays(5)));
        assertFalse(events.reportsKnown(SHARE, TODAY.plusDays(9)));
        Instrument german = new Instrument("DE000DEMO109", "Demo Software SE", "", "EUR", "DE000DEMO109", "DEMO10", BigDecimal.ONE, List.of());
        assertFalse(events.reportsKnown(german, TODAY.plusDays(5)), "the lists of US reports say nothing about a German company");
        calendar.record(List.of(MarketEvent.earnings(EventSubject.company("", "DE000DEMO109", "Demo Software SE"),
                EventTiming.on(TODAY.plusDays(30), MarketPhase.UNKNOWN, GermanMoment.ZONE), EventStatus.CONFIRMED, EventSource.of("comdirect", NOW))));
        assertTrue(events.reportsKnown(german, TODAY.plusDays(5)), "the next report is known, so none comes before it");
    }

    /** Reports of a year, so the next one is due at the end of January, eighteen days from now. */
    private ReportForecast forecast() {
        List<LocalDate> days = List.of(LocalDate.of(2026, 10, 29), LocalDate.of(2026, 7, 30), LocalDate.of(2026, 4, 30), LocalDate.of(2026, 1, 30), LocalDate.of(2025, 10, 30));
        ReportDays directory = (symbol, most) -> days.stream().map(day -> new ReportDays.ReportDay(day.atTime(16, 5).atZone(MarketSession.NEW_YORK).toInstant(), "8-K", "")).toList();
        ReportForecast forecast = new ReportForecast(calendar, () -> directory, null, Runnable::run);
        forecast.past("DMU", 8);
        return forecast;
    }

    @Test void aReportNobodyHasAnnouncedIsStillWarnedOf() {
        LocalDate expected = LocalDate.of(2027, 1, 29);
        Links links = new Links() {
            @Override public EventSubject company(Instrument instrument) {
                return EventSubject.company("DMU", "US000DEMO019", "Demo US Corp");
            }
        };
        links.resolved = true;
        UpcomingEvents events = new CalendarUpcomingEvents(calendar, links, null, forecast());

        UpcomingEvent report = events.nextReport(SHARE).orElseThrow();
        assertTrue(report.guessed());
        assertTrue(report.estimated());
        assertEquals(expected, report.day());
        assertEquals("Quartalszahlen voraussichtlich um den 29. Januar, vor einem Jahr kamen sie am 30. Januar.", report.sentence());
        assertEquals("Quartalszahlen von Demo US voraussichtlich um den 29. Januar, vor einem Jahr kamen sie am 30. Januar.",
                events.nextReport(WARRANT).orElseThrow().sentence());

        assertEquals(List.of(report), events.warnings(SHARE, TODAY, expected.plusDays(20)), "said once");
        assertEquals(List.of(report), events.warnings(SHARE, TODAY, expected.minusDays(10)), "it may come some days earlier");
        assertTrue(events.warnings(SHARE, TODAY, expected.minusDays(11)).isEmpty());
        assertTrue(events.between(SHARE, TODAY, expected.minusDays(1)).isEmpty(), "but its day is the one named");
        assertTrue(events.reportsKnown(SHARE, TODAY.plusDays(3)), "nothing is due in the next three days");
        assertEquals(List.of("Quartalszahlen voraussichtlich in diesen Tagen, vor einem Jahr kamen sie am 30. Januar."),
                at(expected.minusDays(2), links).warnings(SHARE, expected.minusDays(2), expected).stream().map(UpcomingEvent::sentence).toList());

        calendar.record(List.of(report(LocalDate.of(2027, 2, 3), EventStatus.CONFIRMED)));
        assertEquals("Quartalszahlen am Mittwoch, 3. Februar, nach Börsenschluss (ab 22:00 Uhr).", events.nextReport(SHARE).orElseThrow().sentence());
        assertTrue(events.warnings(SHARE, TODAY, expected).isEmpty(), "announced for a later day");
    }

    @Test void theGuessOfASourceRightAfterTheEndIsWarnedOfAsWell() {
        calendar.record(List.of(report(THURSDAY, EventStatus.ESTIMATED)));
        UpcomingEvents events = new CalendarUpcomingEvents(calendar, null, null);
        assertEquals(List.of(THURSDAY), events.warnings(SHARE, TODAY, TODAY.plusDays(1)).stream().map(UpcomingEvent::day).toList(), "it may come some days earlier");
        assertTrue(events.between(SHARE, TODAY, TODAY.plusDays(1)).isEmpty());

        calendar.record(List.of(report(THURSDAY, EventStatus.CONFIRMED)));
        assertTrue(events.warnings(SHARE, TODAY, TODAY.plusDays(1)).isEmpty(), "sold before it comes");
    }

    private UpcomingEvents at(LocalDate day, InstrumentLinks links) {
        EventCalendar later = new EventCalendar(Clock.fixed(day.atTime(11, 0).atZone(GermanMoment.ZONE).toInstant(), GermanMoment.ZONE));
        ReportForecast known = forecast();
        ReportForecast forecast = new ReportForecast(later, () -> (symbol, most) -> List.of(), new ReportForecast.Store() {
            @Override public java.util.Map<String, ReportForecast.Published> load() {
                return java.util.Map.of("DMU", new ReportForecast.Published(NOW, known.past("DMU", 8).stream().map(report -> report.published().atZone(MarketSession.NEW_YORK).toLocalDate()).toList()));
            }

            @Override public void save(java.util.Map<String, ReportForecast.Published> companies) { }
        }, Runnable::run);
        return new CalendarUpcomingEvents(later, links, null, forecast);
    }

    @Test void whereNobodyReportsTheNextDatesOfTheMarketCount() {
        calendar.record(List.of(CalendarItemsTest.economic("Inflation Rate YoY", "USA", TODAY.plusDays(1), LocalTime.of(8, 30), "2.7", "2.6", null),
                CalendarItemsTest.economic("Fed Interest Rate Decision", "USA", THURSDAY, LocalTime.of(14, 0), "3.75", null, null)));
        Instrument index = new Instrument("INDEX", "Demo Index", "", "", "DE000DEMO901", "", BigDecimal.ONE, List.of(), "", "Index");
        Instrument fund = new Instrument("FUND", "Demo World ETF", "", "EUR", "IE000DEMO901", "", BigDecimal.ONE, List.of(), "", "Fonds");
        Instrument gold = new Instrument("GOLD", "Gold", "", "USD", "XC000DEMO901", "", BigDecimal.ONE, List.of());
        UpcomingEvents events = new CalendarUpcomingEvents(calendar, null, null);

        assertEquals(List.of("US-Inflation morgen um 14:30 Uhr."),
                events.warnings(index, TODAY, TODAY.plusDays(28)).stream().map(UpcomingEvent::sentence).toList(), "the decision on Thursday is still far away");
        assertEquals(List.of(THURSDAY), events.warnings(index, THURSDAY.minusDays(1), TODAY.plusDays(28)).stream().map(UpcomingEvent::day).toList());
        assertTrue(events.warnings(index, TODAY, TODAY).isEmpty(), "sold again before the figures");
        assertTrue(events.warnings(fund, TODAY, TODAY.plusDays(28)).isEmpty(), "whoever saves in a fund need not wait for a central bank");
        for (Instrument reportless : List.of(index, fund, gold)) assertTrue(events.reportsKnown(reportless, TODAY.plusDays(28)), reportless.name());
        // On a Friday the next chance to sell is Monday.
        LocalDate friday = LocalDate.of(2027, 1, 15);
        calendar.record(List.of(CalendarItemsTest.economic("Inflation Rate YoY", "Germany", friday.plusDays(3), LocalTime.of(2, 0), "2.0", "2.1", null)));
        assertEquals(List.of(friday.plusDays(3)), events.warnings(index, friday, friday.plusDays(28)).stream().map(UpcomingEvent::day).toList());
    }

    @Test void theMarketsOwnDatesAreFewAndImportant() {
        calendar.record(List.of(CalendarItemsTest.economic("Inflation Rate YoY", "USA", THURSDAY, LocalTime.of(8, 30), "2.7", "2.6", null),
                CalendarItemsTest.economic("Redbook YoY", "USA", THURSDAY, LocalTime.of(8, 55), "5.1", null, null),
                CalendarItemsTest.economic("Fed Interest Rate Decision", "USA", THURSDAY.plusDays(1), LocalTime.of(14, 0), "3.75", null, null)));

        List<UpcomingEvent> found = new CalendarUpcomingEvents(calendar, null, null).market(TODAY, TODAY.plusDays(6));

        assertEquals(List.of("US-Inflation am Donnerstag, 14. Januar, um 14:30 Uhr.", "Zinsentscheid der Fed am Freitag, 15. Januar, um 20:00 Uhr."),
                found.stream().map(UpcomingEvent::sentence).toList());
        assertEquals(UpcomingEvent.Type.CENTRAL_BANK, found.get(1).type());
    }

    @Test void expiryDaysMoveBeforeAHoliday() {
        var newYork = VenueCalendars.newYork();
        assertEquals(LocalDate.of(2027, 1, 15), ExpiryDays.day(YearMonth.of(2027, 1), newYork));
        assertEquals(LocalDate.of(2026, 6, 18), ExpiryDays.day(YearMonth.of(2026, 6), newYork), "19 June is a holiday in New York");
        assertEquals(LocalDate.of(2026, 6, 19), ExpiryDays.day(YearMonth.of(2026, 6), VenueCalendars.of("ETR")));

        ExpiryDays source = new ExpiryDays(newYork, VenueCalendars.of("ETR"), Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));
        EventFeed feed = source.load(EventQuery.between(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 3, 31)));
        assertEquals(List.of("Verfallstag", "Verfallstag", "Großer Verfallstag"),
                feed.events().stream().map(event -> ((EventDetails.Economic) event.details()).title()).toList());
        assertEquals(List.of("USA und Deutschland", "USA und Deutschland", "USA und Deutschland"), feed.events().stream().map(event -> event.subject().country()).toList());
        assertTrue(source.load(EventQuery.day(TODAY)).events().isEmpty());
    }
}
