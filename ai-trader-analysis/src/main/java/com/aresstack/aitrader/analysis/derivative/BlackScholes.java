package com.aresstack.aitrader.analysis.derivative;

/** European option values without dividends. Plain doubles; round where the value leaves the model. */
final class BlackScholes {
    private BlackScholes() {
    }

    static double call(double spot, double strike, double volatility, double rate, double years) {
        if (years <= 0 || volatility <= 0) return Math.max(0, spot - strike * Math.exp(-rate * Math.max(years, 0)));
        if (strike <= 0) return spot;
        double sigmaRootT = volatility * Math.sqrt(years);
        double d1 = (Math.log(spot / strike) + (rate + volatility * volatility / 2) * years) / sigmaRootT;
        double d2 = d1 - sigmaRootT;
        return spot * cdf(d1) - strike * Math.exp(-rate * years) * cdf(d2);
    }

    static double put(double spot, double strike, double volatility, double rate, double years) {
        // Use put-call parity so both sides stay consistent.
        return call(spot, strike, volatility, rate, years) - spot + strike * Math.exp(-rate * Math.max(years, 0));
    }

    /** Standard normal distribution function (Abramowitz and Stegun 26.2.17, error below 7.5e-8). */
    static double cdf(double x) {
        if (x < 0) return 1 - cdf(-x);
        double k = 1 / (1 + 0.2316419 * x);
        double poly = k * (0.319381530 + k * (-0.356563782 + k * (1.781477937 + k * (-1.821255978 + k * 1.330274429))));
        return 1 - Math.exp(-x * x / 2) / Math.sqrt(2 * Math.PI) * poly;
    }
}
