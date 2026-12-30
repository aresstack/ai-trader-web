package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WorldTextTest {
    private static final List<MarketCentre> CENTRES = MarketCentres.major();
    /** Tuesday 22 December 2026, 14:30 UTC: Europe trades, New York has just opened, Asia sleeps. */
    private static final Instant AFTERNOON = Instant.parse("2026-12-22T14:30:00Z");

    @Test void sessionsReadInTheLocalTimeOfTheExchange() {
        assertEquals("offen bis 17:30", WorldText.session(centre("frankfurt"), AFTERNOON));
        assertEquals("offen bis 16:00", WorldText.session(centre("newyork"), AFTERNOON));
        assertEquals("geschlossen · öffnet Mi. 09:00 (in 9 h 30 min)", WorldText.session(centre("tokyo"), AFTERNOON));
        // 03:15 UTC is 12:15 in Tokyo: midday break.
        assertEquals("Mittagspause bis 12:30", WorldText.session(centre("tokyo"), Instant.parse("2026-12-22T03:15:00Z")));
        // 06:00 UTC is 07:00 in Frankfurt: opens later the same day.
        assertEquals("geschlossen · öffnet um 09:00 (in 2 h)", WorldText.session(centre("frankfurt"), Instant.parse("2026-12-22T06:00:00Z")));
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
        assertEquals("comdirect liefert dazu keinen Kurs", WorldText.noPrice("Suchtreffer vorhanden, aber keine Instrumentdetails verfügbar."));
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
