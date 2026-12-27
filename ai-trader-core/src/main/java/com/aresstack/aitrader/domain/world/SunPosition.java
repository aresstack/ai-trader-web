package com.aresstack.aitrader.domain.world;

import java.time.Instant;

/**
 * Where the sun stands overhead at a moment. The globe lights its day side from this point, so
 * the boundary between day and night shows which markets are awake.
 *
 * <p>Low-precision solar coordinates (Astronomical Almanac); good to a fraction of a degree for
 * the decades around 2000, far finer than the display needs.
 */
public final class SunPosition {
    /** 2000-01-01 12:00 UTC as seconds since the epoch. */
    private static final long J2000_EPOCH_SECOND = 946_728_000L;

    private SunPosition() {
    }

    /** The point on earth that has the sun in the zenith at the given instant. */
    public static GeoPoint subsolar(Instant instant) {
        double days = (instant.getEpochSecond() - J2000_EPOCH_SECOND) / 86_400.0;
        double meanLongitude = normalize(280.460 + 0.9856474 * days);
        double meanAnomaly = Math.toRadians(normalize(357.528 + 0.9856003 * days));
        double eclipticLongitude = Math.toRadians(normalize(meanLongitude + 1.915 * Math.sin(meanAnomaly)
                + 0.020 * Math.sin(2 * meanAnomaly)));
        double obliquity = Math.toRadians(23.439 - 0.0000004 * days);
        double declination = Math.asin(Math.sin(obliquity) * Math.sin(eclipticLongitude));
        double rightAscension = Math.toDegrees(Math.atan2(Math.cos(obliquity) * Math.sin(eclipticLongitude),
                Math.cos(eclipticLongitude)));
        // Equation of time in degrees: how far the true sun runs ahead of the mean sun.
        double equationOfTime = GeoPoint.normalizeLongitude(meanLongitude - rightAscension);
        double utcHours = Math.floorMod(instant.getEpochSecond(), 86_400L) / 3600.0;
        double longitude = (12 - utcHours) * 15 - equationOfTime;
        return new GeoPoint(Math.toDegrees(declination), longitude);
    }

    private static double normalize(double degrees) {
        double wrapped = degrees % 360;
        return wrapped < 0 ? wrapped + 360 : wrapped;
    }
}
