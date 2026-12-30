package com.aresstack.aitrader.domain.trading.derivative.pricing;

import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * An express certificate: on every observation day it pays back the nominal with its yield when
 * the underlying stands at or above the redemption level. On the last day the barrier decides:
 * above it the nominal and the yield, below it the nominal in proportion to the underlying.
 *
 * <p>The value is worked back from the last day. What the certificate is worth on the last
 * observation day has a formula. On every observation day it is worth its redemption from the
 * redemption level on, and below it follows a curve, which is kept at evenly spaced logarithmic
 * prices up to that level. What such a curve is worth one period earlier is an average under a
 * lognormal price. It depends only on how many steps two prices lie apart, so one set of weights
 * serves the whole curve.
 */
final class ExpressPricing {
    /** Prices of the curve, more of them when the observation days lie close together. */
    private static final int POINTS = 120;
    private static final int MOST_POINTS = 900;
    /** The least number of steps the price usually covers from one observation day to the next. */
    private static final double STEPS_PER_PERIOD = 5;
    /** So many deviations below the barrier the curve begins; under that it is a straight line to zero. */
    private static final double DEPTH = 4;
    /** Nothing happens that many deviations away. */
    private static final double FAR = 8;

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
    static Optional<ExpressPricing> of(DerivativeTerms terms) {
        CertificateTerms more = terms.certificate();
        if (more.nominal() == null || terms.strike() == null || terms.barrier() == null || more.coupon() == null || terms.valuationDate() == null) {
            return Optional.empty();
        }
        double strike = terms.strike().doubleValue();
        double redemption = more.redemptionLevel() == null ? strike : more.redemptionLevel().doubleValue();
        return Optional.of(new ExpressPricing(more.nominal().doubleValue(), strike, redemption, terms.barrier().doubleValue(),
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
        double[] result = new double[spots.length];
        if (!last.isAfter(today)) {
            for (int i = 0; i < spots.length; i++) result[i] = payout(spots[i], today);
            return result;
        }
        double volatility = Math.max(at.volatility(), 0.005);
        List<LocalDate> ahead = days.stream().filter(day -> day.isAfter(today) && day.isBefore(last)).distinct().toList();
        if (ahead.isEmpty()) {
            Period rest = new Period(today, last, volatility, at);
            for (int i = 0; i < spots.length; i++) result[i] = spots[i] > 0 ? onTheLastDay(spots[i], rest, today) : 0;
            return result;
        }
        double lowest = barrier > 0 ? Math.min(barrier, redemption) : redemption;
        double range = Math.log(redemption / lowest) + DEPTH * volatility * Math.sqrt(years(today, last));
        double shortest = Double.POSITIVE_INFINITY;
        for (int i = 1; i < ahead.size(); i++) shortest = Math.min(shortest, volatility * Math.sqrt(years(ahead.get(i - 1), ahead.get(i))));
        int points = (int) Math.max(POINTS, Math.min(MOST_POINTS, Math.ceil(STEPS_PER_PERIOD * range / shortest)));
        double step = range / (points - 1);

        double[] curve = new double[points];
        Period rest = new Period(ahead.getLast(), last, volatility, at);
        for (int i = 0; i < points; i++) curve[i] = onTheLastDay(redemption * Math.exp((i - points + 1) * step), rest, today);
        for (int k = ahead.size() - 1; k > 0; k--) {
            Weights weights = new Weights(new Period(ahead.get(k - 1), ahead.get(k), volatility, at), step, 1 - points, 2 * points - 1);
            double paid = redeemed(ahead.get(k), today);
            double[] later = evened(curve, step);
            for (int i = 0; i < points; i++) curve[i] = weights.average(later, paid, points - 1 - i);
        }
        Period first = new Period(today, ahead.getFirst(), volatility, at);
        double[] later = evened(curve, step);
        for (int i = 0; i < spots.length; i++) {
            if (spots[i] <= 0) continue;
            double place = points - 1 + Math.log(spots[i] / redemption) / step;
            result[i] = new Weights(first, step, -place, points).average(later, redeemed(ahead.getFirst(), today), 0);
        }
        return result;
    }

    /** What the payout of the last day is worth at the beginning of the period that leads to it. */
    private double onTheLastDay(double spot, Period rest, LocalDate today) {
        double paid = redeemed(last, today);
        if (barrier <= 0) return rest.discount * paid;
        double forward = spot * rest.growth;
        double distance = Math.log(barrier / forward) / rest.deviation;
        return rest.discount * (paid * OptionMath.cdf(rest.deviation / -2 - distance)
                + nominal / strike * forward * OptionMath.cdf(distance - rest.deviation / 2));
    }

    /**
     * Between two points the curve counts as a straight line. Where it is bent, that line covers too much or too
     * little; with its points moved by a twelfth of the bend it covers what the curve does.
     */
    private static double[] evened(double[] curve, double step) {
        double[] result = curve.clone();
        double growth = Math.exp(step);
        double bend = 0;
        for (int i = 1; i < curve.length - 1; i++) {
            bend = curve[i + 1] - curve[i] - (curve[i] - curve[i - 1]) * growth;
            result[i] -= bend / 12;
        }
        result[curve.length - 1] -= bend / 12;
        return result;
    }

    private static double years(LocalDate from, LocalDate to) {
        return ChronoUnit.DAYS.between(from, to) / 365.0;
    }

    /** The time between two days: how far prices spread in it, how much they grow on average and what money loses. */
    private static final class Period {
        private final double deviation;
        private final double growth;
        private final double discount;

        Period(LocalDate from, LocalDate to, double volatility, PricingPoint at) {
            double years = years(from, to);
            deviation = volatility * Math.sqrt(years);
            growth = Math.exp((at.rate() - at.yield()) * years);
            discount = Math.exp(-at.rate() * years);
        }
    }

    /**
     * How much each point of a curve counts for its average one period earlier, by the number of steps the point
     * lies above the price asked for.
     */
    private static final class Weights {
        private final double discount;
        /** What a point contributes to the line that ends there and to the one that begins there. */
        private final double[] ending;
        private final double[] beginning;
        private final double[] both;
        /** The curve below its first point, a straight line to zero, and the chance to end above its last one. */
        private final double[] below;
        private final double[] above;
        private final int from;
        private final int to;

        /** @param first distance of the first point in steps, negative for a point below the price asked for */
        Weights(Period period, double step, double first, int count) {
            discount = period.discount;
            ending = new double[count];
            beginning = new double[count + 1];
            both = new double[count];
            below = new double[count];
            above = new double[count];
            double drift = Math.log(period.growth);
            double width = Math.exp(step) - 1;
            double chanceBefore = 0;
            double shareBefore = 0;
            for (int i = 0; i < count; i++) {
                double distance = ((first + i) * step - drift) / period.deviation;
                double chance = OptionMath.cdf(distance + period.deviation / 2);
                double share = period.growth * OptionMath.cdf(distance - period.deviation / 2);
                // Prices are counted in multiples of the one asked for.
                double price = Math.exp((first + i) * step);
                below[i] = share / price;
                above[i] = 1 - chance;
                if (i > 0) {
                    double left = price / (1 + width);
                    ending[i] = ((share - shareBefore) / left - (chance - chanceBefore)) / width;
                    beginning[i] = chance - chanceBefore - ending[i];
                }
                chanceBefore = chance;
                shareBefore = share;
            }
            for (int i = 0; i < count; i++) both[i] = ending[i] + beginning[i + 1];
            double reach = FAR * period.deviation / step;
            from = (int) Math.max(0, Math.floor(drift / step - reach - first));
            to = (int) Math.min(count - 1, Math.ceil(drift / step + reach - first));
        }

        /**
         * @param paid  what everything above the last point of the curve pays
         * @param shift which of the weights belongs to the first point of the curve
         */
        double average(double[] curve, double paid, int shift) {
            int top = curve.length - 1;
            double sum = curve[0] * (below[shift] + beginning[shift + 1]) + curve[top] * ending[shift + top] + paid * above[shift + top];
            for (int i = Math.max(1, from - shift); i <= Math.min(top - 1, to - shift); i++) sum += curve[i] * both[shift + i];
            return discount * sum;
        }
    }

    static OptionalDouble payout(DerivativeTerms terms, double spot, LocalDate today) {
        return of(terms).map(express -> OptionalDouble.of(express.payout(spot, today))).orElse(OptionalDouble.empty());
    }
}
