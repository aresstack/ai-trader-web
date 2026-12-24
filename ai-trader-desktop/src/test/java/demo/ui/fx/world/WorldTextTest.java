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

    @Test void theClockShowsLocalTimeAndUtc() {
        assertEquals("Di. 22.12.2026 · 15:30 · 14:30 UTC", WorldText.clock(AFTERNOON, ZoneId.of("Europe/Berlin")));
    }

    @Test void waitingTimesUseTheirTwoLargestUnits() {
        assertEquals("in 45 min", WorldText.span(Duration.ofMinutes(45)));
        assertEquals("in 1 min", WorldText.span(Duration.ofSeconds(20)));
        assertEquals("in 3 h 20 min", WorldText.span(Duration.ofMinutes(200)));
        assertEquals("in 2 h", WorldText.span(Duration.ofHours(2)));
        assertEquals("in 2 T 4 h", WorldText.span(Duration.ofHours(52)));
        assertEquals("in 0 min", WorldText.span(Duration.ofSeconds(-5)));
    }

    @Test void saysHowMuchOfTheNewsIsOnTheMap() {
        com.aresstack.aitrader.application.world.HeadlinePlaces places =
                com.aresstack.aitrader.application.world.HeadlinePlaces.bundled();
        List<com.aresstack.aitrader.domain.NewsHeadline> headlines = List.of(
                headline("1", "Japan raises forecast"), headline("2", "Tokyo stocks close higher"),
                headline("3", "Quarterly figures beat expectations"));

        assertEquals("Meldungen · keine geladen",
                WorldText.news(com.aresstack.aitrader.application.world.WorldNews.none()));
        assertEquals("Meldungen · 2 von 3 verortet, 1 Land",
                WorldText.news(com.aresstack.aitrader.application.world.WorldNews.of(headlines, places, null)));
        assertEquals("Meldungen · 1, keine nennt ein Land", WorldText.news(
                com.aresstack.aitrader.application.world.WorldNews.of(headlines.subList(2, 3), places, null)));
    }

    @Test void aHeadlinesTimeGetsShorterTheNewerItIs() {
        ZoneId berlin = ZoneId.of("Europe/Berlin");

        assertEquals("09:05", WorldText.headlineTime(Instant.parse("2026-12-22T08:05:00Z"), AFTERNOON, berlin));
        assertEquals("So. 18:00", WorldText.headlineTime(Instant.parse("2026-12-20T17:00:00Z"), AFTERNOON, berlin));
        assertEquals("01.12.", WorldText.headlineTime(Instant.parse("2026-12-01T10:00:00Z"), AFTERNOON, berlin));
        assertEquals("", WorldText.headlineTime(null, AFTERNOON, berlin));
    }

    @Test void aCountryWithFewHeadlinesStaysVisibleBesideOneWithMany() {
        assertEquals(0, WorldText.heat(0, 40));
        assertEquals(1.0, WorldText.heat(40, 40), 1e-9);
        assertTrue(WorldText.heat(2, 40) > 0.4);
        assertTrue(WorldText.heat(2, 40) < WorldText.heat(10, 40));
    }

    private static com.aresstack.aitrader.domain.NewsHeadline headline(String id, String title) {
        return new com.aresstack.aitrader.domain.NewsHeadline(id, AFTERNOON, title, "Test", List.of(), List.of());
    }

    private static MarketCentre centre(String id) {
        return CENTRES.stream().filter(centre -> centre.id().equals(id)).findFirst().orElseThrow();
    }

    @Test void aSectorOnTheCardNamesItsCompaniesAndItsShare() {
        assertEquals("Automobil · 12 Unternehmen · 38 %",
                WorldText.sector(new com.aresstack.aitrader.application.world.WorldSectors.Part("Automobil", 12, 0.375)));
    }

    @Test void theNoteOfALayerSaysInHowManyCountriesTheSectorSits() {
        var de = new com.aresstack.aitrader.domain.MarketGeography.Country("DE", "Deutschland", "Europa");
        var sectors = com.aresstack.aitrader.application.world.WorldSectors.of(List.of(
                new com.aresstack.aitrader.application.MarketMap.Company("DE0001", "A", de, List.of("Chemie"), List.of())));

        assertEquals("1 Land · je kräftiger, desto mehr Unternehmen", WorldText.layerNote("Chemie", sectors));
        assertEquals("Kein Land mit Unternehmen dieser Branche.", WorldText.layerNote("Bergbau", sectors));
    }
}
