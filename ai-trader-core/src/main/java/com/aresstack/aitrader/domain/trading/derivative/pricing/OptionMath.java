package com.aresstack.aitrader.domain.trading.derivative.pricing;

/**
 * Values of European options and of options with a barrier that counts all the time, after
 * Black-Scholes with a continuous yield and Reiner-Rubinstein. Plain doubles per unit of the
 * underlying; round where a value leaves the model.
 */
public final class OptionMath {
    private OptionMath() {
    }

    public static double call(double spot, double strike, double volatility, double rate, double yield, double years) {
        if (years <= 0) return Math.max(0, spot - strike);
        double forwardSpot = spot * Math.exp(-yield * years);
        double strikeNow = strike * Math.exp(-rate * years);
        if (strike <= 0) return forwardSpot - strikeNow;
        if (volatility <= 0) return Math.max(0, forwardSpot - strikeNow);
        double deviation = volatility * Math.sqrt(years);
        double d1 = Math.log(forwardSpot / strikeNow) / deviation + deviation / 2;
        return forwardSpot * cdf(d1) - strikeNow * cdf(d1 - deviation);
    }

    /** Put-call parity keeps both sides consistent. */
    public static double put(double spot, double strike, double volatility, double rate, double yield, double years) {
        double years0 = Math.max(years, 0);
        return Math.max(0, call(spot, strike, volatility, rate, yield, years) - spot * Math.exp(-yield * years0) + strike * Math.exp(-rate * years0));
    }

    /** A put that is worth nothing any more once the underlying has touched a barrier below. */
    public static double downOutPut(double spot, double strike, double barrier, double volatility, double rate, double yield, double years) {
        if (spot <= barrier || strike <= barrier) return 0;
        if (years <= 0) return Math.max(0, strike - spot);
        if (volatility <= 0) return calm(spot, barrier, rate, yield, years) ? put(spot, strike, 0, rate, yield, years) : 0;
        Terms t = new Terms(spot, strike, barrier, volatility, rate, yield, years, -1, 1);
        return clamp(t.a() - t.b() + t.c() - t.d(), put(spot, strike, volatility, rate, yield, years));
    }

    /** A put that comes into being only when the underlying touches a barrier below. */
    public static double downInPut(double spot, double strike, double barrier, double volatility, double rate, double yield, double years) {
        double plain = put(spot, strike, volatility, rate, yield, years);
        if (spot <= barrier) return plain;
        if (strike <= barrier) return plain;
        return Math.max(0, plain - downOutPut(spot, strike, barrier, volatility, rate, yield, years));
    }

    /** A call that is worth nothing any more once the underlying has touched a barrier above. */
    public static double upOutCall(double spot, double strike, double barrier, double volatility, double rate, double yield, double years) {
        if (spot >= barrier || strike >= barrier) return 0;
        if (years <= 0) return Math.max(0, spot - strike);
        if (volatility <= 0) return calm(spot, barrier, rate, yield, years) ? call(spot, strike, 0, rate, yield, years) : 0;
        Terms t = new Terms(spot, strike, barrier, volatility, rate, yield, years, 1, -1);
        return clamp(t.a() - t.b() + t.c() - t.d(), call(spot, strike, volatility, rate, yield, years));
    }

    /**
     * How likely the underlying touched a barrier on the way from one price to another, both on the
     * same side of it: the Brownian bridge between the two ends.
     */
    public static double touchProbability(double from, double to, double barrier, double volatility, double years) {
        if (barrier <= 0) return 0;
        boolean below = from > barrier;
        if (from == barrier || (below ? to <= barrier : to >= barrier)) return 1;
        if (volatility <= 0 || years <= 0) return 0;
        return Math.exp(-2 * Math.log(from / barrier) * Math.log(to / barrier) / (volatility * volatility * years));
    }

    /** Whether an underlying without fluctuation stays on its side of the barrier until the end. */
    private static boolean calm(double spot, double barrier, double rate, double yield, double years) {
        double end = spot * Math.exp((rate - yield) * years);
        return spot > barrier ? end > barrier : end < barrier;
    }

    /** Keep a difference of large terms inside its bounds: never negative, never above the plain option. */
    private static double clamp(double value, double plain) {
        return Double.isFinite(value) ? Math.max(0, Math.min(value, plain)) : 0;
    }

    /** The four building blocks of Reiner and Rubinstein; phi is 1 for a call and -1 for a put, eta 1 for a barrier below and -1 above. */
    private record Terms(double spot, double strike, double barrier, double volatility, double rate, double yield, double years, int phi, int eta) {
        private double deviation() {
            return volatility * Math.sqrt(years);
        }

        private double mu() {
            return (rate - yield - volatility * volatility / 2) / (volatility * volatility);
        }

        private double plain(double x, int sign) {
            return phi * spot * Math.exp(-yield * years) * cdf(sign * x) - phi * strike * Math.exp(-rate * years) * cdf(sign * (x - deviation()));
        }

        private double mirrored(double y) {
            double distance = Math.log(barrier / spot);
            return phi * spot * Math.exp(-yield * years) * scaled(2 * (mu() + 1) * distance, eta * y)
                    - phi * strike * Math.exp(-rate * years) * scaled(2 * mu() * distance, eta * (y - deviation()));
        }

        double a() {
            return plain(Math.log(spot / strike) / deviation() + (1 + mu()) * deviation(), phi);
        }

        double b() {
            return plain(Math.log(spot / barrier) / deviation() + (1 + mu()) * deviation(), phi);
        }

        double c() {
            return mirrored(Math.log(barrier * barrier / (spot * strike)) / deviation() + (1 + mu()) * deviation());
        }

        double d() {
            return mirrored(Math.log(barrier / spot) / deviation() + (1 + mu()) * deviation());
        }
    }

    /** exp(exponent) times the normal distribution at x, also where the first grows beyond all bounds while the second vanishes. */
    private static double scaled(double exponent, double x) {
        double probability = cdf(x);
        if (probability <= 0) return 0;
        double logarithm = exponent + Math.log(probability);
        return logarithm < -700 ? 0 : Math.exp(logarithm);
    }

    /** Standard normal distribution function after Hart, in the form given by West (2005); accurate to about 1e-15. */
    public static double cdf(double x) {
        double distance = Math.abs(x);
        double tail;
        if (distance > 37) {
            tail = 0;
        } else {
            double density = Math.exp(-distance * distance / 2);
            if (distance < 7.07106781186547) {
                double above = 3.52624965998911E-02 * distance + 0.700383064443688;
                above = above * distance + 6.37396220353165;
                above = above * distance + 33.912866078383;
                above = above * distance + 112.079291497871;
                above = above * distance + 221.213596169931;
                above = above * distance + 220.206867912376;
                double below = 8.83883476483184E-02 * distance + 1.75566716318264;
                below = below * distance + 16.064177579207;
                below = below * distance + 86.7807322029461;
                below = below * distance + 296.564248779674;
                below = below * distance + 637.333633378831;
                below = below * distance + 793.826512519948;
                below = below * distance + 440.413735824752;
                tail = density * above / below;
            } else {
                double fraction = distance + 0.65;
                fraction = distance + 4 / fraction;
                fraction = distance + 3 / fraction;
                fraction = distance + 2 / fraction;
                fraction = distance + 1 / fraction;
                tail = density / fraction / 2.506628274631;
            }
        }
        return x > 0 ? 1 - tail : tail;
    }
}
