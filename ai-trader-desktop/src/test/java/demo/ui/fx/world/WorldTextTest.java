package demo.ui.fx.world;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WorldTextTest {
    private static final List<MarketCentre> CENTRES = MarketCentres.major();
    /** Tuesday 22 December 2026, 14:30 UTC: Europe trades, New York has just opened, Asia sleeps. */
    private static final Instant AFTERNOON = Instant.parse("2026-12-22T14:30:00Z");

    @Test void sessionsReadInGermanTime() {
        assertEquals("offen bis 17:30", session("frankfurt", AFTERNOON));
        assertEquals("offen bis 22:00", session("newyork", AFTERNOON));
        assertEquals("geschlossen · öffnet um 15:30 (in 5 h 30 min)", session("newyork", Instant.parse("2026-12-22T09:00:00Z")));
        assertEquals("geschlossen · öffnet Mi. 01:00 (in 9 h 30 min)", session("tokyo", AFTERNOON));
        // 03:15 UTC is 12:15 in Tokyo: midday break.
        assertEquals("Mittagspause bis 04:30", session("tokyo", Instant.parse("2026-12-22T03:15:00Z")));
        // 06:00 UTC is 07:00 in Frankfurt: opens later the same day.
        assertEquals("geschlossen · öffnet um 09:00 (in 2 h)", session("frankfurt", Instant.parse("2026-12-22T06:00:00Z")));
    }

    private static String session(String centre, Instant now) {
        return WorldText.session(centre(centre), now);
    }

    @Test void aDateIsNamedInGermanWithItsTimeInGermany() {
        LocalDate day = LocalDate.of(2026, 12, 22);
        CalendarItem sales = item(EventKind.ECONOMIC_RELEASE, "USA", EventTiming.at(day, LocalTime.of(8, 30), MarketSession.NEW_YORK), "Retail Sales MoM", "0.3");
        assertEquals("Heute 14:30 · US-Einzelhandelsumsatz", WorldText.date(sales, day));
        assertEquals("Morgen 14:30 · US-Einzelhandelsumsatz", WorldText.date(sales, day.minusDays(1)));
        assertEquals("Di. 22.12. 14:30 · US-Einzelhandelsumsatz", WorldText.date(sales, null));
        assertEquals("erwartet 0,3 %", WorldText.expected(sales));
        CalendarItem summit = item(EventKind.POLITICS, "USA", EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN), "Demogipfel", null);
        assertEquals("Heute · Demogipfel", WorldText.date(summit, day));
        assertEquals("", WorldText.expected(summit), "the country stands above it already");
    }

    private static CalendarItem item(EventKind kind, String country, EventTiming timing, String title, String expected) {
        EventCalendar calendar = new EventCalendar(Clock.fixed(AFTERNOON, ZoneId.of("Europe/Berlin")));
        EventDetails.Reading reading = expected == null ? null : new EventDetails.Reading(new BigDecimal(expected), "%", "");
        calendar.record(List.of(MarketEvent.of(kind, EventSubject.country(country), timing, EventStatus.CONFIRMED, EventSource.of("Test", AFTERNOON))
                .withDetails(new EventDetails.Economic(title, null, reading, null))));
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(calendar.all()).get(0);
    }

    @Test void localTimeNamesMissingHolidayRules() {
        assertEquals("Ortszeit 15:30", WorldText.localTime(centre("frankfurt"), AFTERNOON));
        assertEquals("Ortszeit 23:30 · Feiertage nicht hinterlegt", WorldText.localTime(centre("tokyo"), AFTERNOON));
    }

    @Test void regionsCountTheirOpenPlaces() {
        assertEquals("Asien-Pazifik · 0 von 7 offen", WorldText.region(MarketRegion.ASIA_PACIFIC, CENTRES, AFTERNOON));
        assertEquals("Europa & Afrika · 5 von 5 offen", WorldText.region(MarketRegion.EUROPE_AFRICA, CENTRES, AFTERNOON));
        assertEquals("Amerika · 3 von 3 offen", WorldText.region(MarketRegion.AMERICAS, CENTRES, AFTERNOON));
    }

    @Test void theReasonForAMissingPriceIsASentenceWithoutTechnicalWords() {
        assertEquals("comdirect liefert dazu keinen Kurs", WorldText.noPrice("Näheres zu diesem Wertpapier ist gerade nicht zu bekommen."));
        assertEquals("comdirect liefert dazu keinen Kurs", WorldText.noPrice("Es gibt Treffer, aber der Broker liefert keine Angaben dazu."));
        assertEquals("comdirect liefert dazu keinen Kurs", WorldText.noPrice(""));
    }

    @Test void theClockShowsTheUsersTime() {
        assertEquals("Di. 22.12.2026 · 15:30", WorldText.clock(AFTERNOON, ZoneId.of("Europe/Berlin")));
    }

    @Test void runningEventsAreCounted() {
        assertEquals("Kein laufender Vorgang", WorldText.events(0));
        assertEquals("1 laufender Vorgang", WorldText.events(1));
        assertEquals("3 laufende Vorgänge", WorldText.events(3));
    }

    @Test void waitingTimesUseTheirTwoLargestUnits() {
        assertEquals("in 45 min", WorldText.span(Duration.ofMinutes(45)));
        assertEquals("in 1 min", WorldText.span(Duration.ofSeconds(20)));
        assertEquals("in 3 h 20 min", WorldText.span(Duration.ofMinutes(200)));
        assertEquals("in 2 h", WorldText.span(Duration.ofHours(2)));
        assertEquals("in 2 T 4 h", WorldText.span(Duration.ofHours(52)));
        assertEquals("in 0 min", WorldText.span(Duration.ofSeconds(-5)));
    }

    @Test void aCountryWithFewEventsStaysVisibleBesideOneWithMany() {
        assertEquals(0, WorldText.heat(0, 40));
        assertEquals(1.0, WorldText.heat(40, 40), 1e-9);
        assertTrue(WorldText.heat(2, 40) > 0.4);
        assertTrue(WorldText.heat(2, 40) < WorldText.heat(10, 40));
    }

    @Test void aMoveOnTheGlobeIsShortAndNeverAZeroWithASign() {
        assertEquals("+0,8\u00a0%", WorldText.rounded(0.84));
        assertEquals("-1,2\u00a0%", WorldText.rounded(-1.16));
        assertEquals("0,0\u00a0%", WorldText.rounded(-0.04));
        assertEquals(0, WorldText.direction(-0.04));
        assertEquals(-1, WorldText.direction(-0.05));
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 30);
        assertEquals("heute", WorldText.onDay(today, today));
        assertEquals("am Di. 29.12.", WorldText.onDay(today.minusDays(1), today));
    }

    private static MarketCentre centre(String id) {
        return CENTRES.stream().filter(centre -> centre.id().equals(id)).findFirst().orElseThrow();
    }
}
