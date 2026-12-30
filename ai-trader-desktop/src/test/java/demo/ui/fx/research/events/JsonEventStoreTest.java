package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventCoverage;
import com.aresstack.aitrader.application.events.EventQuery;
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
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The calendar file keeps every observation with source and time of knowledge; a broken file costs nothing but itself. */
class JsonEventStoreTest {
    private static final Instant NOW = Instant.parse("2027-01-18T11:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("Europe/Berlin"));
    private static final LocalDate DAY = LocalDate.of(2027, 1, 20);

    @Test void everyKindOfEventComesBackAsRecorded(@TempDir Path home) {
        Path file = home.resolve("events").resolve("calendar.json");
        EventSource source = new EventSource("Testimport", "https://example.invalid/kalender", NOW);
        EventSubject company = EventSubject.company("TESTA", "DE000TEST001", "Test AG").withClassification("Technologie", "Testbranche")
                .withMarketCap(new BigDecimal("38250000000"), "USD");
        List<MarketEvent> events = List.of(
                MarketEvent.earnings(company, EventTiming.us(DAY, MarketPhase.AFTER_CLOSE).withRawText("Jan 20/a"), EventStatus.CONFIRMED, source)
                        .withPeriod("Q4").withDetails(new EventDetails.Earnings(new BigDecimal("1.25"), null, new BigDecimal("2000000000"), null, "USD")),
                MarketEvent.earnings(company, EventTiming.us(DAY.minusDays(91), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, source).withPeriod("Q3")
                        .withDetails(new EventDetails.Earnings(new BigDecimal("1.10"), new BigDecimal("1.19"), null, null, "USD", new BigDecimal("-6.22"))),
                MarketEvent.earnings(EventSubject.ofSymbol("TESTB"), EventTiming.undated("Jan 05/b"), EventStatus.UNKNOWN, source),
                MarketEvent.of(EventKind.EX_DIVIDEND, company, EventTiming.us(DAY.minusDays(1), MarketPhase.UNKNOWN), EventStatus.CONFIRMED, source)
                        .withDetails(new EventDetails.Dividend(new BigDecimal("0.50"), "USD")),
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("US"), EventTiming.at(DAY, LocalTime.of(8, 30), MarketSession.NEW_YORK),
                        EventStatus.CONFIRMED, source).withDetails(new EventDetails.Economic("Testindex",
                        new EventDetails.Reading(new BigDecimal("3.1"), "%", "Nov"), new EventDetails.Reading(new BigDecimal("3.0"), "%", "Dez"), null)),
                MarketEvent.of(EventKind.STOCK_SPLIT, company, EventTiming.on(DAY.plusDays(5), MarketPhase.UNKNOWN, MarketSession.BERLIN).withRawText("Aktiensplit 5:1"),
                        EventStatus.CONFIRMED, source),
                // Before its first day at an exchange a company has a name and nothing else.
                MarketEvent.of(EventKind.LISTING, EventSubject.company("", "", "Test Neuland AG"), EventTiming.on(DAY.plusDays(6), MarketPhase.UNKNOWN, MarketSession.BERLIN),
                        EventStatus.ESTIMATED, source),
                MarketEvent.of(EventKind.EXCHANGE_HOLIDAY, EventSubject.country("Japan"), EventTiming.on(DAY.plusDays(7), MarketPhase.UNKNOWN, MarketSession.BERLIN)
                        .withRawText("Testfeiertag"), EventStatus.CONFIRMED, source).withDetails(new EventDetails.Economic("Börse geschlossen", null, null, null)));
        EventCalendar calendar = new EventCalendar(CLOCK, new JsonEventStore(file));
        calendar.record(events, List.of(new EventCoverage("Testimport", Set.of(EventKind.EARNINGS_RELEASE), DAY, DAY.plusDays(4), NOW)));
        assertTrue(Files.isRegularFile(file));

        JsonEventStore reopened = new JsonEventStore(file);
        assertEquals(events, reopened.load().observations());
        EventCalendar restored = new EventCalendar(CLOCK, reopened);
        CalendarEntry report = restored.earnings("DE000TEST001").next().orElseThrow();
        assertEquals("Jan 20/a", report.timing().rawText());
        assertEquals(NOW, report.firstKnownAt());
        assertEquals("https://example.invalid/kalender", report.source().url());
        assertTrue(restored.covered(EventKind.EARNINGS_RELEASE, DAY.plusDays(2)));
        assertFalse(restored.covered(EventKind.ECONOMIC_RELEASE, DAY));
        assertEquals(3, restored.entries(EventQuery.between(DAY.minusDays(1), DAY)).size());
    }

    @Test void anUnreadableFileIsSetAsideAndTheCalendarStartsEmpty(@TempDir Path home) throws Exception {
        Path file = home.resolve("calendar.json");
        Files.writeString(file, "{ das ist kein JSON");
        EventCalendar calendar = new EventCalendar(CLOCK, new JsonEventStore(file));
        assertTrue(calendar.all().isEmpty());
        assertTrue(Files.exists(home.resolve("calendar.json.unreadable")));
        calendar.record(List.of(MarketEvent.earnings(EventSubject.ofSymbol("TESTA"), EventTiming.us(DAY, MarketPhase.UNKNOWN), EventStatus.UNKNOWN,
                EventSource.of("Testimport", NOW))));
        assertEquals(1, new JsonEventStore(file).load().observations().size());
    }
}
