package com.aresstack.aitrader.domain.world;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.MarketCentre.Phase;
import com.aresstack.aitrader.domain.world.MarketCentre.Session;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class MarketCentreTest {
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");
    private final MarketCentre tokyo = new MarketCentre("tokyo", "Tokio", "Japan Exchange", "JP", MarketRegion.ASIA_PACIFIC,
            new GeoPoint(35.68, 139.77), TradingCalendar.weekdays(TOKYO, LocalTime.of(9, 0), LocalTime.of(15, 30), null),
            LocalTime.of(11, 30), LocalTime.of(12, 30));

    @Test void aTradingDayRunsThroughMorningBreakAfternoonAndClose() {
        // 22 December 2026 is a Tuesday.
        assertSession(Phase.CLOSED, "2026-12-22T09:00", at("2026-12-22T08:00"));
        assertSession(Phase.OPEN, "2026-12-22T11:30", at("2026-12-22T09:00"));
        assertSession(Phase.BREAK, "2026-12-22T12:30", at("2026-12-22T12:00"));
        assertSession(Phase.OPEN, "2026-12-22T15:30", at("2026-12-22T12:30"));
        assertSession(Phase.CLOSED, "2026-12-23T09:00", at("2026-12-22T15:30"));
    }

    @Test void theWeekendWaitsForMonday() {
        assertSession(Phase.CLOSED, "2026-12-28T09:00", at("2026-12-26T10:00"));
        assertSession(Phase.CLOSED, "2026-12-28T09:00", at("2026-12-25T16:00"));
    }

    @Test void anExchangeWithoutBreakTradesThrough() {
        MarketCentre seoul = new MarketCentre("seoul", "Seoul", "Korea Exchange", "KR", MarketRegion.ASIA_PACIFIC,
                new GeoPoint(37.57, 126.98), TradingCalendar.weekdays(TOKYO, LocalTime.of(9, 0), LocalTime.of(15, 30), null),
                null, null);
        Session noon = seoul.sessionAt(at("2026-12-22T12:00"));
        assertTrue(noon.open());
        assertEquals(at("2026-12-22T15:30"), noon.nextChange());
        assertEquals(LocalTime.of(12, 0), seoul.localTime(at("2026-12-22T12:00")));
    }

    @Test void aBreakNeedsStartAndEndInOrder() {
        TradingCalendar calendar = TradingCalendar.weekdays(TOKYO, LocalTime.of(9, 0), LocalTime.of(15, 30), null);
        GeoPoint place = new GeoPoint(0, 0);
        assertThrows(IllegalArgumentException.class, () -> new MarketCentre("x", "X", "X", "XX", MarketRegion.AMERICAS,
                place, calendar, LocalTime.of(12, 0), null));
        assertThrows(IllegalArgumentException.class, () -> new MarketCentre("x", "X", "X", "XX", MarketRegion.AMERICAS,
                place, calendar, LocalTime.of(13, 0), LocalTime.of(12, 0)));
    }

    private void assertSession(Phase phase, String nextChangeLocal, Instant instant) {
        Session session = tokyo.sessionAt(instant);
        assertEquals(phase, session.phase(), instant.toString());
        assertEquals(at(nextChangeLocal), session.nextChange(), instant.toString());
    }

    private static Instant at(String local) {
        return LocalDateTime.parse(local).atZone(TOKYO).toInstant();
    }
}
