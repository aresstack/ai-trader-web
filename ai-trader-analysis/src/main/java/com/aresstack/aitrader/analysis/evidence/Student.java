package com.aresstack.aitrader.analysis.evidence;

/**
 * Student's t distribution: how far an average may lie from the truth by chance when it rests on a
 * limited number of independent observations. With many of them it is the normal distribution, with
 * few it demands far more.
 */
final class Student {
    private Student() {
    }

    /** Probability that chance alone gives a value of at least {@code t}. */
    static double above(double t, double freedom) {
        if (Double.isNaN(t) || !(freedom > 0)) return 1;
        double tail = 0.5 * beta(freedom / (freedom + t * t), freedom / 2, 0.5);
        return t >= 0 ? tail : 1 - tail;
    }

    /** The value that chance exceeds with the given probability, for probabilities below one half. */
    static double limit(double probability, double freedom) {
        double low = 0;
        double high = 2;
        while (above(high, freedom) > probability && high < 1e6) high *= 2;
        for (int i = 0; i < 80; i++) {
            double middle = (low + high) / 2;
            if (above(middle, freedom) > probability) low = middle;
            else high = middle;
        }
        return (low + high) / 2;
    }

    /** Regularised incomplete beta function by its continued fraction. */
    private static double beta(double x, double a, double b) {
        if (x <= 0) return 0;
        if (x >= 1) return 1;
        double front = Math.exp(logGamma(a + b) - logGamma(a) - logGamma(b) + a * Math.log(x) + b * Math.log1p(-x));
        // The fraction converges quickly on one side only; the other side follows by symmetry.
        return x < (a + 1) / (a + b + 2) ? front * fraction(x, a, b) / a : 1 - front * fraction(1 - x, b, a) / b;
    }

    private static double fraction(double x, double a, double b) {
        double tiny = 1e-300;
        double c = 1;
        double d = 1 - (a + b) * x / (a + 1);
        d = 1 / (Math.abs(d) < tiny ? tiny : d);
        double result = d;
        for (int m = 1; m <= 300; m++) {
            double even = m * (b - m) * x / ((a + 2 * m - 1) * (a + 2 * m));
            d = 1 + even * d;
            d = 1 / (Math.abs(d) < tiny ? tiny : d);
            c = 1 + even / c;
            if (Math.abs(c) < tiny) c = tiny;
            result *= d * c;
            double odd = -(a + m) * (a + b + m) * x / ((a + 2 * m) * (a + 2 * m + 1));
            d = 1 + odd * d;
            d = 1 / (Math.abs(d) < tiny ? tiny : d);
            c = 1 + odd / c;
            if (Math.abs(c) < tiny) c = tiny;
            double change = d * c;
            result *= change;
            if (Math.abs(change - 1) < 1e-12) break;
        }
        return result;
    }

    /** Stirling's series; exact enough from 7 on, smaller arguments are raised to there. */
    private static double logGamma(double x) {
        double shift = 0;
        while (x < 7) shift -= Math.log(x++);
        double square = 1 / (x * x);
        return shift + (x - 0.5) * Math.log(x) - x + 0.5 * Math.log(2 * Math.PI)
                + (1.0 / 12 - square * (1.0 / 360 - square * (1.0 / 1260 - square / 1680))) / x;
    }
}
