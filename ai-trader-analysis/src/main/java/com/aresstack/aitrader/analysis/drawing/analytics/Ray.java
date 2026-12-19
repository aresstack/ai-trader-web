package com.aresstack.aitrader.analysis.drawing.analytics;

/**
 * A ray starting at an origin, used by Fibonacci and Gann fans.
 *
 * @param ratio   the ratio that produced the ray
 * @param originX time position of the origin
 * @param originY price of the origin
 * @param slope   price change per time unit; the ray runs towards {@code direction}
 * @param direction +1 when the ray runs to the right (later times), -1 to the left
 */
public record Ray(Ratio ratio, double originX, double originY, double slope, int direction) {
    /** Price of the ray's line at the given time position. */
    public double priceAt(double x) {
        return originY + slope * (x - originX);
    }
}
