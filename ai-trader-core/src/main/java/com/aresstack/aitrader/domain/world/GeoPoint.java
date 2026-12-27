package com.aresstack.aitrader.domain.world;

/**
 * A place on the globe in degrees: latitude north positive (-90 to 90), longitude east positive
 * (-180 to 180).
 */
public record GeoPoint(double latitude, double longitude) {
    public GeoPoint {
        if (Double.isNaN(latitude) || latitude < -90 || latitude > 90) {
            throw new IllegalArgumentException("latitude out of range: " + latitude);
        }
        if (Double.isNaN(longitude)) throw new IllegalArgumentException("longitude is not a number");
        longitude = normalizeLongitude(longitude);
    }

    /** Wraps any longitude into -180 (inclusive) to 180 (exclusive). */
    public static double normalizeLongitude(double longitude) {
        double wrapped = (longitude + 180) % 360;
        if (wrapped < 0) wrapped += 360;
        return wrapped - 180;
    }
}
