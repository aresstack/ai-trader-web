package com.aresstack.aitrader.domain.trading.derivative.pricing;

import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalDouble;
import java.util.TreeSet;

/**
 * An express certificate: on every observation day it pays back the nominal with its yield when
 * the underlying stands at or above the redemption level. On the last day the barrier decides:
 * above it the nominal and the yield, below it the nominal in proportion to the underlying.
 *
 * <p>The value is worked back from the last day, one observation day at a time, on a grid of
 * prices; between two grid points the later value is taken as a straight line, for which the
 * expected value under a lognormal price is exact.
 */
final class ExpressPricing {
    private static final int GRID = 60;
    private static final double WIDTH = 5.5;

    private final double nominal;
    private final double strike;
    private final double redemption;
    private final double barrier;
    private final double coupon;
    private final LocalDate start;
    private final LocalDate last;
    private final List<LocalDate> days;

    private ExpressPricing(double nominal, double strike, double redemption, double barrier, double coupon, LocalDate start,
                           LocalDate last, List<LocalDate> days) {
        this.nominal = nominal;
        this.strike = strike;
        this.redemption = redemption;
        this.barrier = barrier;
        this.coupon = coupon;
        this.start = start;
        this.last = last;
        this.days = days;
    }

    /** Empty when a term the payout depends on is missing. */
    static java.util.Optional<ExpressPricing> of(DerivativeTerms terms) {
        CertificateTerms more = terms.certificate();
        if (more.nominal() == null || terms.strike() == null || terms.barrier() == null || more.coupon() == null || terms.valuationDate() == null) {
            return java.util.Optional.empty();
        }
        double strike = terms.strike().doubleValue();
        double redemption = more.redemptionLevel() == null ? strike : more.redemptionLevel().doubleValue();
        return java.util.Optional.of(new ExpressPricing(more.nominal().doubleValue(), strike, redemption, terms.barrier().doubleValue(),
                more.coupon().doubleValue(), more.startDay(), terms.valuationDate(), more.observationDays()));
    }

    /** What an early redemption on a day pays; the yield counts from the first day of the term. */
    double redeemed(LocalDate day, LocalDate today) {
        LocalDate from = start == null ? today : start;
        double years = from == null || day == null ? 0 : Math.max(0, ChronoUnit.DAYS.between(from, day)) / 365.0;
        return nominal * (1 + coupon * years);
    }

    double payout(double spot, LocalDate today) {
        return spot >= barrier ? redeemed(last, today) : nominal * spot / strike;
    }

    double value(PricingPoint at) {
        return values(at, new double[] {at.spot()})[0];
    }

    /** The value at several prices of the underlying at once; hardly more work than at one. */
    double[] values(PricingPoint at, double[] spots) {
        LocalDate today = at.day() == null ? last.minusDays(Math.round(at.years() * 365)) : at.day();
        List<LocalDate> ahead = new ArrayList<>(days.stream().filter(day -> day.isAfter(today) && day.isBefore(last)).toList());
        ahead.add(last);
        double[] result = new double[spots.length];
        if (!last.isAfter(today)) {
            for (int i = 0; i < spots.length; i++) result[i] = payout(spots[i], today);
            return result;
        }
        double volatility = Math.max(at.volatility(), 0.005);
        double reach = WIDTH * volatility * Math.sqrt(Math.max(ChronoUnit.DAYS.between(today, last), 1) / 365.0);
        double low = Arrays.stream(spots).filter(spot -> spot > 0).min().orElse(strike) * Math.exp(-reach);
        double high = Arrays.stream(spots).max().orElse(strike) * Math.exp(reach);
        double[] nodes = nodes(Math.min(low, barrier * 0.8), Math.max(high, Math.max(redemption, strike) * 1.25));
        double[] left = new double[nodes.length];
        double[] right = new double[nodes.length];
        for (int j = 0; j < nodes.length; j++) {
            left[j] = nodes[j] <= barrier ? nominal * nodes[j] / strike : redeemed(last, today);
            right[j] = nodes[j] >= barrier ? redeemed(last, today) : nominal * nodes[j] / strike;
        }
        for (int i = ahead.size() - 2; i >= 0; i--) {
            double years = ChronoUnit.DAYS.between(ahead.get(i), ahead.get(i + 1)) / 365.0;
            double[] nextLeft = new double[nodes.length];
            double[] nextRight = new double[nodes.length];
            double paid = redeemed(ahead.get(i), today);
            for (int j = 0; j < nodes.length; j++) {
                double held = nodes[j] > redemption ? 0 : expected(nodes, left, right, nodes[j], volatility, at.rate(), at.yield(), years);
                nextLeft[j] = nodes[j] <= redemption ? held : paid;
                nextRight[j] = nodes[j] >= redemption ? paid : held;
            }
            left = nextLeft;
            right = nextRight;
        }
        double years = ChronoUnit.DAYS.between(today, ahead.get(0)) / 365.0;
        for (int i = 0; i < spots.length; i++) result[i] = expected(nodes, left, right, spots[i], volatility, at.rate(), at.yield(), years);
        return result;
    }

    /** Evenly spaced logarithmic prices, with every level at which the payout jumps on a grid point. */
    private double[] nodes(double low, double high) {
        TreeSet<Double> all = new TreeSet<>();
        double step = Math.log(high / low) / GRID;
        for (int j = 0; j <= GRID; j++) all.add(low * Math.exp(step * j));
        all.add(barrier);
        all.add(redemption);
        return all.stream().mapToDouble(Double::doubleValue).toArray();
    }

    /** The discounted expected value of a piecewise straight line; left and right values may differ at a point where it jumps. */
    private static double expected(double[] nodes, double[] left, double[] right, double spot, double volatility, double rate, double yield, double years) {
        if (spot <= 0) return 0;
        double discount = Math.exp(-rate * years);
        double forward = spot * Math.exp((rate - yield) * years);
        double deviation = volatility * Math.sqrt(years);
        // Below the first point the value goes to zero in a straight line, above the last one it stays.
        double sum = 0;
        double cdf1 = 0;
        double cdf2 = 0;
        for (int j = 0; j <= nodes.length; j++) {
            double next1 = 1;
            double next2 = 1;
            if (j < nodes.length) {
                double d = Math.log(nodes[j] / forward) / deviation;
                next2 = OptionMath.cdf(d + deviation / 2);
                next1 = OptionMath.cdf(d - deviation / 2);
            }
            double slope;
            double offset;
            if (j == 0) {
                slope = left[0] / nodes[0];
                offset = 0;
            } else if (j == nodes.length) {
                slope = 0;
                offset = right[nodes.length - 1];
            } else {
                slope = (left[j] - right[j - 1]) / (nodes[j] - nodes[j - 1]);
                offset = right[j - 1] - slope * nodes[j - 1];
            }
            sum += offset * (next2 - cdf2) + slope * forward * (next1 - cdf1);
            cdf1 = next1;
            cdf2 = next2;
        }
        return discount * sum;
    }

    static OptionalDouble payout(DerivativeTerms terms, double spot, LocalDate today) {
        return of(terms).map(express -> OptionalDouble.of(express.payout(spot, today))).orElse(OptionalDouble.empty());
    }
}
