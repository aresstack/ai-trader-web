package com.aresstack.aitrader.domain.world;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class SunPositionTest {
    @Test void standsOverTheEquatorAtTheEquinoxAndOverTheTropicsAtTheSolstices() {
        assertEquals(0, SunPosition.subsolar(Instant.parse("2026-03-20T12:00:00Z")).latitude(), 0.5);
        assertEquals(23.44, SunPosition.subsolar(Instant.parse("2026-06-21T12:00:00Z")).latitude(), 0.1);
        assertEquals(-23.44, SunPosition.subsolar(Instant.parse("2026-12-21T12:00:00Z")).latitude(), 0.1);
    }

    @Test void standsNearGreenwichAtNoonUtcShiftedByTheEquationOfTime() {
        // Early November the true sun runs about 16 minutes ahead: at 12:00 UTC it has passed Greenwich.
        assertEquals(-4.1, SunPosition.subsolar(Instant.parse("2026-11-03T12:00:00Z")).longitude(), 0.3);
        // Mid February it runs about 14 minutes behind: at midnight UTC it has not reached the date line yet.
        assertEquals(-176.5, SunPosition.subsolar(Instant.parse("2026-02-11T00:00:00Z")).longitude(), 0.3);
    }

    @Test void movesFifteenDegreesWestEveryHour() {
        Instant start = Instant.parse("2026-12-22T14:30:00Z");
        double before = SunPosition.subsolar(start).longitude();
        double after = SunPosition.subsolar(start.plus(Duration.ofHours(1))).longitude();
        assertEquals(-15, GeoPoint.normalizeLongitude(after - before), 0.05);
    }

    @Test void geoPointWrapsLongitudeAndRejectsImpossibleLatitudes() {
        assertEquals(-170, new GeoPoint(10, 190).longitude(), 1e-9);
        assertEquals(170, new GeoPoint(10, -190).longitude(), 1e-9);
        assertEquals(-180, new GeoPoint(0, 180).longitude(), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(91, 0));
    }
}
