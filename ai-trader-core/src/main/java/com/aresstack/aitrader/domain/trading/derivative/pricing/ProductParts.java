package com.aresstack.aitrader.domain.trading.derivative.pricing;

import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A product taken apart into what it is made of: a share of the underlying, a fixed amount and
 * options with and without a barrier. The payout on the last day and the value before it follow
 * from the same parts, so both can never contradict each other.
 *
 * @param parts what one unit is made of
 * @param size  units per piece: the ratio, or 1 for a product that is described by its nominal
 * @param inSettlementCurrency whether the amounts are in the currency the product pays in already
 */
record ProductParts(List<Part> parts, double size, boolean inSettlementCurrency) {
    sealed interface Part {
        /** What the part pays on the last day. */
        double payout(double spot, boolean touched);

        /** What the part is worth before that. */
        double value(PricingPoint at);
    }

    record Share(double weight) implements Part {
        @Override public double payout(double spot, boolean touched) {
            return weight * spot;
        }

        @Override public double value(PricingPoint at) {
            return weight * at.spot() * Math.exp(-at.yield() * at.years());
        }
    }

    /** An amount paid on the last day in any case. */
    record Amount(double amount) implements Part {
        @Override public double payout(double spot, boolean touched) {
            return amount;
        }

        @Override public double value(PricingPoint at) {
            return amount * Math.exp(-at.rate() * at.years());
        }
    }

    record Call(double strike, double weight) implements Part {
        @Override public double payout(double spot, boolean touched) {
            return weight * Math.max(0, spot - strike);
        }

        @Override public double value(PricingPoint at) {
            return weight * OptionMath.call(at.spot(), strike, at.volatility(), at.rate(), at.yield(), at.years());
        }
    }

    record Put(double strike, double weight) implements Part {
        @Override public double payout(double spot, boolean touched) {
            return weight * Math.max(0, strike - spot);
        }

        @Override public double value(PricingPoint at) {
            return weight * OptionMath.put(at.spot(), strike, at.volatility(), at.rate(), at.yield(), at.years());
        }
    }

    /** A put that ends when the underlying touches a barrier below. */
    record DownOutPut(double strike, double barrier, double weight) implements Part {
        @Override public double payout(double spot, boolean touched) {
            return touched || spot <= barrier ? 0 : weight * Math.max(0, strike - spot);
        }

        @Override public double value(PricingPoint at) {
            return at.touched() ? 0 : weight * OptionMath.downOutPut(at.spot(), strike, barrier, at.volatility(), at.rate(), at.yield(), at.years());
        }
    }

    /** A put that exists only after the underlying touched a barrier below. */
    record DownInPut(double strike, double barrier, double weight) implements Part {
        @Override public double payout(double spot, boolean touched) {
            return touched || spot <= barrier ? weight * Math.max(0, strike - spot) : 0;
        }

        @Override public double value(PricingPoint at) {
            return weight * (at.touched() ? OptionMath.put(at.spot(), strike, at.volatility(), at.rate(), at.yield(), at.years())
                    : OptionMath.downInPut(at.spot(), strike, barrier, at.volatility(), at.rate(), at.yield(), at.years()));
        }
    }

    /** A call that ends when the underlying touches a barrier above. */
    record UpOutCall(double strike, double barrier, double weight) implements Part {
        @Override public double payout(double spot, boolean touched) {
            return touched || spot >= barrier ? 0 : weight * Math.max(0, spot - strike);
        }

        @Override public double value(PricingPoint at) {
            return at.touched() ? 0 : weight * OptionMath.upOutCall(at.spot(), strike, barrier, at.volatility(), at.rate(), at.yield(), at.years());
        }
    }

    /** A put that pays only when the underlying ends below a barrier; the price before the last day does not count. */
    record EndPut(double strike, double barrier, double weight) implements Part {
        @Override public double payout(double spot, boolean touched) {
            return spot < barrier ? weight * Math.max(0, strike - spot) : 0;
        }

        @Override public double value(PricingPoint at) {
            // A put struck at the barrier plus the fixed difference between both strikes, paid below the barrier.
            double below = OptionMath.put(at.spot(), barrier, at.volatility(), at.rate(), at.yield(), at.years());
            double deviation = at.volatility() * Math.sqrt(Math.max(at.years(), 0));
            double forward = Math.log(at.spot() / barrier) + (at.rate() - at.yield()) * at.years();
            double chance = deviation <= 0 ? (forward < 0 ? 1 : 0) : OptionMath.cdf(-(forward / deviation - deviation / 2));
            return weight * (below + (strike - barrier) * Math.exp(-at.rate() * at.years()) * chance);
        }
    }

    double payout(double spot, boolean touched) {
        double sum = 0;
        for (Part part : parts) sum += part.payout(spot, touched);
        return Math.max(0, sum) * size;
    }

    double value(PricingPoint at) {
        double sum = 0;
        for (Part part : parts) sum += part.value(at);
        return Math.max(0, sum) * size;
    }

    /**
     * Take a product apart; empty for a kind that is no sum of such parts or when a term is missing.
     *
     * @param interestYears years the interest of a bond counts for, from the purchase to the last day
     */
    static Optional<ProductParts> of(DerivativeTerms terms, double interestYears) {
        CertificateTerms more = terms.certificate();
        Double strike = number(terms.strike());
        Double cap = number(terms.cap());
        Double barrier = number(terms.barrier());
        Double ratio = number(terms.ratio());
        List<Part> parts = new ArrayList<>();
        switch (terms.type()) {
            case CLASSIC_CALL -> {
                if (strike == null) return Optional.empty();
                parts.add(new Call(strike, 1));
            }
            case CLASSIC_PUT -> {
                if (strike == null) return Optional.empty();
                parts.add(new Put(strike, 1));
            }
            case DISCOUNT_CALL -> {
                if (strike == null || cap == null) return Optional.empty();
                parts.add(new Call(strike, 1));
                parts.add(new Call(cap, -1));
            }
            case DISCOUNT_PUT -> {
                if (strike == null || cap == null) return Optional.empty();
                parts.add(new Put(strike, 1));
                parts.add(new Put(cap, -1));
            }
            case DISCOUNT_CERTIFICATE -> {
                if (cap == null) return Optional.empty();
                parts.add(new Share(1));
                parts.add(new Call(cap, -1));
            }
            case BONUS_CERTIFICATE -> {
                Double bonus = number(more.bonusLevel());
                if (bonus == null || barrier == null) return Optional.empty();
                parts.add(new Share(1));
                if (!Boolean.TRUE.equals(more.barrierTouched())) parts.add(new DownOutPut(bonus, barrier, 1));
                if (cap != null) parts.add(new Call(cap, -1));
            }
            case REVERSE_BONUS_CERTIFICATE -> {
                // The strike is the reverse level: the product pays its distance to the underlying.
                Double bonus = number(more.bonusLevel());
                if (strike == null || bonus == null || barrier == null) return Optional.empty();
                parts.add(new Put(strike, 1));
                if (!Boolean.TRUE.equals(more.barrierTouched())) parts.add(new UpOutCall(bonus, barrier, 1));
                if (cap != null) parts.add(new Put(cap, -1));
            }
            case OUTPERFORMANCE_CERTIFICATE, RANGE_CERTIFICATE -> {
                Double participation = number(more.participation());
                if (strike == null || participation == null) return Optional.empty();
                parts.add(new Share(1));
                parts.add(new Call(strike, participation - 1));
                if (cap != null) parts.add(new Call(cap, -participation));
            }
            case INDEX_CERTIFICATE, BASKET_CERTIFICATE, UNDERLYING -> parts.add(new Share(1));
            case REVERSE_CONVERTIBLE -> {
                Double nominal = number(more.nominal());
                if (strike == null || nominal == null) return Optional.empty();
                double coupon = more.coupon() == null ? 0 : more.coupon().doubleValue();
                double shares = nominal / strike;
                parts.add(new Amount(nominal * (1 + coupon * Math.max(0, interestYears))));
                if (barrier == null) parts.add(new Put(strike, -shares));
                else if (more.barrierAtEnd()) parts.add(new EndPut(strike, barrier, -shares));
                else if (Boolean.TRUE.equals(more.barrierTouched())) parts.add(new Put(strike, -shares));
                else parts.add(new DownInPut(strike, barrier, -shares));
                return Optional.of(new ProductParts(parts, 1, true));
            }
            case CAPITAL_PROTECTION -> {
                Double nominal = number(more.nominal());
                if (strike == null || nominal == null) return Optional.empty();
                double protection = more.protection() == null ? 1 : more.protection().doubleValue();
                double participation = more.participation() == null ? 1 : more.participation().doubleValue();
                double units = nominal * participation / strike;
                parts.add(new Amount(nominal * protection));
                parts.add(new Call(strike, units));
                if (cap != null) parts.add(new Call(cap, -units));
                return Optional.of(new ProductParts(parts, 1, true));
            }
            default -> {
                return Optional.empty();
            }
        }
        if (terms.type() == com.aresstack.aitrader.domain.trading.derivative.ProductType.UNDERLYING && ratio == null) ratio = 1.0;
        return ratio == null || ratio <= 0 ? Optional.empty() : Optional.of(new ProductParts(parts, ratio, false));
    }

    private static Double number(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }
}
