package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventCountries;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The dates of politics and central banks: the shipped list, and what the event calendar makes of it. */
class WorldDatesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-04T09:00:00Z"), BERLIN);
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 4);
    private static final EventQuery YEAR = EventQuery.between(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));

    private final EventCalendar calendar = new EventCalendar(CLOCK);

    private static List<CalendarItem> items(List<CalendarEntry> entries) {
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(entries);
    }

    private static WorldDates of(String... lines) {
        List<WorldDates.Entry> read = WorldDates.read(List.of(lines));
        return new WorldDates(WorldDates.NAME, () -> read, CLOCK);
    }

    // ── The list ────────────────────────────────────────────────

    @Test void everyLineOfTheListIsCompleteAndPlacedOnTheGlobe() {
        HeadlinePlaces places = HeadlinePlaces.bundled();
        WorldTopics topics = WorldTopics.bundled();
        List<WorldDates.Entry> entries = WorldDates.bundled(CLOCK).entries();
        assertTrue(entries.size() > 60, entries.size() + " dates");
        LocalDate before = LocalDate.MIN;
        for (WorldDates.Entry entry : entries) {
            assertFalse(entry.first().isBefore(before), "Reihenfolge: " + entry.title());
            before = entry.first();
            assertFalse(places.countries(entry.country()).isEmpty(), "Land auf der Kugel: " + entry.country());
            for (String name : entry.country().split(" und ")) assertEquals(name, EventCountries.name(name), "Name wie im Kalender");
            assertTrue(entry.meaning().endsWith(".") && entry.meaning().split("[.?!](\\s|$)").length <= 3, "Ein bis zwei Sätze: " + entry.meaning());
            assertTrue(entry.url().startsWith("https://"), entry.url());
            for (String id : entry.cases()) {
                String[] parts = id.split("@");
                WorldTopic topic = topics.topic(parts[0]).orElseThrow(() -> new AssertionError("Vorgang " + id + " gibt es nicht: " + entry.title()));
                assertEquals(topic.perCountry(), parts.length == 2, "Mit Land nur, wo es je Land einen Vorgang gibt: " + id);
            }
        }
    }

    @Test void theCalendarFilesTheListUnderPoliticsAndCentralBanks() {
        calendar.addSource(WorldDates.bundled(CLOCK));
        calendar.refresh(YEAR);
        List<CalendarItem> items = items(calendar.entries(YEAR));
        long known = WorldDates.bundled(CLOCK).entries().stream().filter(WorldDates.Entry::dayKnown).count();
        assertEquals(known, items.size(), "every date is one entry");
        for (CalendarItem item : items) {
            boolean bank = item.entry().kind() == EventKind.CENTRAL_BANK;
            assertEquals(bank ? CalendarItem.Group.CENTRAL_BANK : CalendarItem.Group.POLITICS, item.group(), item.title());
            assertEquals(bank ? "zinsentscheid" : "politik", item.topic().id(), item.title());
            assertEquals(((EventDetails.Economic) item.entry().details()).title(), item.title());
            assertFalse(CalendarText.story(item).isEmpty(), item.title());
        }
        assertEquals(CalendarItem.Size.LARGE, size(items, "Zinsentscheid der Fed"));
        assertEquals(CalendarItem.Size.LARGE, size(items, "Zollpause zwischen den USA und China endet"));
        assertEquals(CalendarItem.Size.MEDIUM, size(items, "Präsidentschaftswahl in Frankreich"));
        assertEquals(CalendarItem.Size.MEDIUM, size(items, "Frist für den US-Haushalt"));
        assertEquals(CalendarItem.Size.SMALL, size(items, "Landtagswahl in Niedersachsen"));
        assertEquals(CalendarItem.Size.SMALL, size(items, "Parlamentswahl in Estland"));
    }

    private static CalendarItem.Size size(List<CalendarItem> items, String title) {
        return items.stream().filter(item -> item.title().equals(title)).findFirst().orElseThrow(() -> new AssertionError(title)).size();
    }

    @Test void aLineThatCannotBeReadNamesItself() {
        IllegalArgumentException wrong = assertThrows(IllegalArgumentException.class, () -> of("2027-02-30\t\tpolitik\tUSA\tDemowahl\tfest\t\tText.\tDemo\thttps://demo.invalid"));
        assertTrue(wrong.getMessage().contains("Demowahl"), wrong.getMessage());
        assertThrows(IllegalArgumentException.class, () -> of("2027-02-03\t\tpolitik\tUSA\tDemowahl\tfest"));
        assertThrows(IllegalArgumentException.class, () -> of("2027-02-03\t\tpolitik\tUSA\tDemowahl\tvielleicht\t\tText.\tDemo\thttps://demo.invalid"));
        assertThrows(IllegalArgumentException.class, () -> of("2027-03-03..2027-02-03\t\tpolitik\tUSA\tDemowahl\tfest\t\tText.\tDemo\thttps://demo.invalid"));
    }

    // ── In the calendar ─────────────────────────────────────────

    private static final String SUMMIT = "2027-01-21\t\tpolitik\tEuroraum\tDemogipfel\tfest\t\tHier steht, worum es dabei geht.\tDemo\thttps://demo.invalid/gipfel";
    private static final String RATES = "2027-01-27\t14:00 America/New_York\tnotenbank\tUSA\tZinsentscheid der Fed\tfest\tfed\tHier steht, was diesmal besonders ist.\tFed\thttps://demo.invalid/fed";
    private static final String SPAN = "2027-02-01..2027-03-31\t\tpolitik\tUSA\tDemofrist\terwartet\tus-haushalt\tHier steht, was dann geschieht und warum.\tDemo\thttps://demo.invalid/frist";

    @Test void aPeriodIsNoDateOfTheCalendar() {
        WorldDates dates = of(SUMMIT, SPAN);
        calendar.addSource(dates);
        calendar.refresh(YEAR);
        assertEquals(List.of("Demogipfel"), items(calendar.entries(YEAR)).stream().map(CalendarItem::title).toList());
        assertEquals(List.of("Demofrist"), dates.withoutDay(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 10)).stream().map(WorldDates.Entry::title).toList());
        assertTrue(dates.withoutDay(TODAY, LocalDate.of(2027, 1, 31)).isEmpty());
        assertTrue(calendar.covered(EventKind.POLITICS, LocalDate.of(2027, 3, 1)), "somebody has looked");
    }

    @Test void aDateMovedInALaterListLeavesItsOldDay() {
        calendar.addSource(of(SUMMIT, RATES));
        calendar.refresh(YEAR);
        assertEquals(2, items(calendar.entries(YEAR)).size());

        // The next version of the program, a day later, with the summit moved and the meeting called off.
        List<WorldDates.Entry> later = WorldDates.read(List.of(SUMMIT.replace("2027-01-21", "2027-02-18")));
        calendar.addSource(new WorldDates(WorldDates.NAME, () -> later, Clock.offset(CLOCK, Duration.ofDays(1))));
        calendar.refresh(YEAR);

        List<CalendarItem> items = items(calendar.entries(YEAR));
        assertEquals(List.of(LocalDate.of(2027, 2, 18)), items.stream().map(CalendarItem::day).toList());
        assertEquals("Demogipfel", items.get(0).title());
    }

    @Test void theMeetingAnotherSourceListsWithItsRateStaysOneEntryAndKeepsItsStory() {
        LocalDate day = LocalDate.of(2027, 1, 27);
        calendar.addSource(of(RATES));
        calendar.record(List.of(new MarketEvent(EventKind.ECONOMIC_RELEASE, EventSubject.country("US"), EventTiming.at(day, LocalTime.of(14, 0), MarketSession.NEW_YORK),
                EventStatus.CONFIRMED, EventSource.of("Finviz", CLOCK.instant()), "", new EventDetails.Economic("Fed Interest Rate Decision",
                new EventDetails.Reading(new BigDecimal("4.25"), "%", ""), new EventDetails.Reading(new BigDecimal("4.25"), "%", ""), null))));
        calendar.refresh(YEAR);
        List<CalendarItem> items = items(calendar.entries(YEAR));
        assertEquals(1, items.size());
        CalendarItem fed = items.get(0);
        assertEquals("Zinsentscheid der Fed", fed.title());
        assertEquals("erwartet 4,25 %", CalendarText.note(fed));
        assertEquals("Hier steht, was diesmal besonders ist.", CalendarText.story(fed));
        assertEquals("20:00", fed.moment().shortText());
        assertEquals("Finviz, Politik-Kalender", CalendarText.sources(fed));
        assertEquals(1, CalendarText.rows(fed).size(), "the meeting itself has no figures to show");
    }

    @Test void whatIsOnlyExpectedSaysSoWithoutACompany() {
        calendar.addSource(of(SUMMIT.replace("\tfest\t", "\terwartet\t")));
        calendar.refresh(YEAR);
        assertEquals("Der Tag steht noch nicht endgültig fest.", CalendarText.certainty(items(calendar.entries(YEAR)).get(0)));
    }

    // ── Wording ─────────────────────────────────────────────────

    @ParameterizedTest @CsvSource(delimiter = '|', value = {
            "2027-01-21 | 2027-01-21 | am Donnerstag, 21. Januar",
            "2027-01-05 | 2027-01-05 | morgen",
            "2027-06-01 | 2027-06-30 | im Juni",
            "2027-02-01 | 2027-03-31 | im Februar oder März",
            "2027-04-01 | 2027-11-30 | zwischen April und November",
            "2027-09-01 | 2027-11-11 | zwischen dem 1. September und dem 11. November",
            "2027-01-01 | 2027-01-31 | bis 31. Januar",
            "2028-02-01 | 2028-02-29 | im Februar 2028"})
    void aPeriodIsToldInWords(LocalDate first, LocalDate last, String words) {
        assertEquals(words, WorldDates.when(first, last, TODAY));
    }
}
