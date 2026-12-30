package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.world.WorldCase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a running event is heading for, from the list of political dates and from the calendar. */
class CaseDatesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** 29 December 2026, the day of the invented headlines. */
    private static final Clock CLOCK = Clock.fixed(CaseFixture.NOW, BERLIN);
    private static final String LIST = """
            2027-01-27\t14:00 America/New_York\tnotenbank\tUSA\tZinsentscheid der Fed\tfest\tfed\tDas ist diesmal besonders wichtig.\tFed\thttps://demo.invalid/fed
            2027-03-17\t14:00 America/New_York\tnotenbank\tUSA\tZinsentscheid der Fed\tfest\tfed\tDas ist beim nächsten Mal wichtig.\tFed\thttps://demo.invalid/fed
            2027-02-01..2027-03-31\t\tpolitik\tUSA\tDemogrenze erreicht\terwartet\tus-haushalt\tDann geht das Geld langsam aus.\tDemo\thttps://demo.invalid/grenze
            2027-03-19\t\tpolitik\tUSA\tDemofrist\tfest\tus-haushalt\tDann stehen die Behörden vielleicht still.\tDemo\thttps://demo.invalid/frist
            2027-04-11\t\tpolitik\tFrankreich\tPräsidentschaftswahl in Frankreich\tfest\twahl@FR\tDas kann den Euro bewegen und die Banken.\tDemo\thttps://demo.invalid/wahl
            2026-12-01\t\tpolitik\tUSA\tVorbei\tfest\tus-haushalt\tDas war schon und zählt nicht mehr.\tDemo\thttps://demo.invalid/vorbei
            """;

    private final WorldCases cases = CaseFixture.cases(
            "2026-12-29T14:00:00Z | Reuters | Fed officials see case for higher rates",
            "2026-12-29T13:00:00Z | dpa-AFX | Shutdown droht: US-Kongress streitet über den Haushalt",
            "2026-12-29T12:00:00Z | dpa-AFX | Wahlkampf in Frankreich: Präsidentschaftswahl wird knapp",
            "2026-12-29T11:00:00Z | dpa-AFX | Wahlkampf in Brasilien: Präsidentschaftswahl wird knapp",
            "2026-12-29T10:00:00Z | Reuters | US consumer prices rise faster than expected");
    private final EventCalendar calendar = new EventCalendar(CLOCK);
    private final List<WorldDates.Entry> list = WorldDates.read(LIST.lines().toList());
    private final CaseDates dates = new CaseDates(new WorldDates(WorldDates.NAME, () -> list, CLOCK), () -> Optional.of(calendar), WorldTopics.bundled(),
            HeadlinePlaces.bundled(), CLOCK);

    private List<CaseDates.Ahead> of(String id) {
        WorldCase found = cases.read().find(id).orElseThrow(() -> new AssertionError(cases.read().cases().stream().map(WorldCase::id).toList().toString()));
        return dates.of(found);
    }

    private void release(String title, String country, LocalDate day, LocalTime time, String consensus) {
        calendar.record(List.of(new MarketEvent(EventKind.ECONOMIC_RELEASE, EventSubject.country(country), EventTiming.at(day, time, MarketSession.NEW_YORK), EventStatus.CONFIRMED,
                new EventSource("Finviz", "https://demo.invalid/kalender", CLOCK.instant()), "", new EventDetails.Economic(title, null, new EventDetails.Reading(new BigDecimal(consensus), "%", ""), null))));
    }

    @Test void anEventKnowsWhatTheListSaysAboutIt() {
        List<CaseDates.Ahead> fed = of("fed");
        assertEquals(List.of(LocalDate.of(2027, 1, 27), LocalDate.of(2027, 3, 17)), fed.stream().map(CaseDates.Ahead::first).toList());
        assertEquals("am Mittwoch, 27. Januar, um 20:00 Uhr: Zinsentscheid der Fed", fed.get(0).line(dates.today()));
        assertEquals("am Sonntag, 11. April: Präsidentschaftswahl in Frankreich", of("wahl@FR").get(0).line(dates.today()));
        assertTrue(of("wahl@BR").isEmpty(), "an election elsewhere is another event");
    }

    @Test void aPeriodStandsWhereItsMiddleIs() {
        assertEquals(List.of("Demogrenze erreicht", "Demofrist"), of("us-haushalt").stream().map(CaseDates.Ahead::title).toList());
        assertEquals("voraussichtlich im Februar oder März: Demogrenze erreicht", of("us-haushalt").get(0).line(dates.today()));
        assertEquals("02–03/27", of("us-haushalt").get(0).shortDay());
        assertEquals("19.03.27", of("us-haushalt").get(1).shortDay());
    }

    @Test void theCalendarAddsTheNextFiguresAndWhatIsExpected() {
        release("Inflation Rate YoY", "United States", LocalDate.of(2027, 1, 13), LocalTime.of(8, 30), "3.1");
        release("Inflation Rate YoY", "Germany", LocalDate.of(2027, 1, 7), LocalTime.of(8, 0), "2.1");
        release("Fed Interest Rate Decision", "United States", LocalDate.of(2027, 1, 27), LocalTime.of(14, 0), "4.25");

        List<CaseDates.Ahead> inflation = of("inflation@US");
        assertEquals(1, inflation.size(), "the German figures belong to another event");
        assertEquals("am Mittwoch, 13. Januar, um 14:30 Uhr: US-Inflation, erwartet 3,1 %", inflation.get(0).line(dates.today()));
        assertEquals("Finviz", inflation.get(0).publisher());
        assertEquals("https://demo.invalid/kalender", inflation.get(0).url());

        List<CaseDates.Ahead> fed = of("fed");
        assertEquals(2, fed.size(), "the meeting both name is one");
        assertEquals("am Mittwoch, 27. Januar, um 20:00 Uhr: Zinsentscheid der Fed, erwartet 4,25 %", fed.get(0).line(dates.today()));
        assertEquals("Das ist diesmal besonders wichtig.", fed.get(0).meaning());
    }

    @Test void theCalendarOpensADateItHasNotReadYet() {
        CaseDates.Ahead april = of("wahl@FR").get(0);
        assertEquals("", dates.key(april), "the calendar has no such source yet");
        calendar.addSource(dates.politics());
        assertEquals("politics-frankreich-pr-sidentschaftswahl-in-frankreich-2027-04-11", dates.key(april));
        assertEquals("central-bank-usa-zinsentscheid-2027-01-27", dates.key(of("fed").get(0)));
        assertEquals("", dates.key(of("us-haushalt").get(0)), "a period has no page");
        assertFalse(calendar.all().isEmpty());
    }

    @Test void withoutACalendarNothingIsKnown() {
        assertTrue(CaseDates.none(CLOCK).of(cases.read().cases().get(0)).isEmpty());
    }
}
