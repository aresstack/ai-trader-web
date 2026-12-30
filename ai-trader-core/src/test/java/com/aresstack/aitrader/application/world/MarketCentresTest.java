package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MarketCentresTest {
    @Test void everySessionOfTheDayHasTradingPlacesWithUniqueIds() {
        List<MarketCentre> centres = MarketCentres.major();
        Set<String> ids = new HashSet<>();
        for (MarketCentre centre : centres) assertTrue(ids.add(centre.id()), centre.id() + " twice");
        for (MarketRegion region : MarketRegion.values()) {
            assertTrue(centres.stream().anyMatch(centre -> centre.region() == region), region.name());
        }
    }

    @Test void frankfurtRestsOverChristmasAndSaysThatItKnowsItsHolidays() {
        MarketCentre frankfurt = centre("frankfurt");
        assertTrue(frankfurt.calendar().holidaysKnown());
        ZoneId berlin = frankfurt.calendar().zone();
        // Thursday 24 December 2026 at noon: closed until Monday the 28th.
        MarketCentre.Session session = frankfurt.sessionAt(LocalDateTime.parse("2026-12-24T12:00").atZone(berlin).toInstant());
        assertEquals(MarketCentre.Phase.CLOSED, session.phase());
        assertEquals(LocalDateTime.parse("2026-12-28T09:00"), session.nextChange().atZone(berlin).toLocalDateTime());
    }

    @Test void placesWithoutHolidayRulesSaySo() {
        assertFalse(centre("tokyo").calendar().holidaysKnown());
        assertFalse(centre("shanghai").calendar().holidaysKnown());
        assertTrue(centre("newyork").calendar().holidaysKnown());
        assertTrue(centre("london").calendar().holidaysKnown());
    }

    @Test void newYorkClosesEarlyOnTheDayAfterThanksgiving() {
        MarketCentre newYork = centre("newyork");
        ZoneId zone = newYork.calendar().zone();
        MarketCentre.Session session = newYork.sessionAt(LocalDateTime.parse("2026-11-27T10:00").atZone(zone).toInstant());
        assertEquals(MarketCentre.Phase.OPEN, session.phase());
        assertEquals(LocalDateTime.parse("2026-11-27T13:00"), session.nextChange().atZone(zone).toLocalDateTime());
        // Thanksgiving itself: closed until the shortened Friday.
        MarketCentre.Session holiday = newYork.sessionAt(LocalDateTime.parse("2026-11-26T10:00").atZone(zone).toInstant());
        assertEquals(MarketCentre.Phase.CLOSED, holiday.phase());
        assertEquals(LocalDateTime.parse("2026-11-27T09:30"), holiday.nextChange().atZone(zone).toLocalDateTime());
    }

    @Test void londonMakesUpChristmasDaysThatFallOnAWeekend() {
        // 2026: Boxing Day is a Saturday and is made up on Monday the 28th.
        assertTrue(MarketCentres.london(2026).containsAll(Set.of(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 28))));
        // 2027: both days fall on the weekend and move to Monday and Tuesday.
        assertTrue(MarketCentres.london(2027).containsAll(Set.of(LocalDate.of(2027, 12, 27), LocalDate.of(2027, 12, 28))));
        assertFalse(MarketCentres.london(2027).contains(LocalDate.of(2027, 12, 25)));
    }

    private static MarketCentre centre(String id) {
        return MarketCentres.major().stream().filter(centre -> centre.id().equals(id)).findFirst().orElseThrow();
    }
}
