package com.aresstack.aitrader.domain.trading.derivative.pricing;

import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.time.LocalDate;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Payout and value of every product kind the system knows, per piece. Amounts are in the currency
 * of the underlying unless {@link #inSettlementCurrency} says otherwise; converting them is up to
 * the caller. Knock-out products are worth their distance to the strike, factor products follow
 * {@link #factorGrowth} from a price that is known.
 */
public final class ProductPricing {
    private ProductPricing() {
    }

    /** Whether the value before the last day depends on the volatility and on a last day. */
    public static boolean needsVolatility(ProductType type) {
        return switch (type) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT, DISCOUNT_CERTIFICATE, BONUS_CERTIFICATE, REVERSE_BONUS_CERTIFICATE,
                 EXPRESS_CERTIFICATE, REVERSE_CONVERTIBLE, CAPITAL_PROTECTION, OUTPERFORMANCE_CERTIFICATE, RANGE_CERTIFICATE -> true;
            default -> false;
        };
    }

    /** Whether the product is described by a nominal and pays in its own currency, whatever the underlying trades in. */
    public static boolean inSettlementCurrency(ProductType type) {
        return type == ProductType.REVERSE_CONVERTIBLE || type == ProductType.CAPITAL_PROTECTION || type == ProductType.EXPRESS_CERTIFICATE;
    }

    /**
     * What one piece pays on the last day; empty for an unknown kind or when a term is missing.
     *
     * @param touched       whether the barrier was touched on the way
     * @param interestYears years the interest of a bond counts for
     * @param today         day the holding began, for a product whose yield counts from an unknown day
     */
    public static OptionalDouble payout(DerivativeTerms terms, double spot, boolean touched, double interestYears, LocalDate today) {
        if (terms.type().hasBarrier()) return knockOut(terms, spot);
        if (terms.type() == ProductType.EXPRESS_CERTIFICATE) return ExpressPricing.payout(terms, spot, today);
        return ProductParts.of(terms, interestYears).map(parts -> OptionalDouble.of(parts.payout(spot, touched))).orElse(OptionalDouble.empty());
    }

    /** What one piece is worth at a moment before the last day. */
    public static OptionalDouble value(DerivativeTerms terms, PricingPoint at, double interestYears) {
        if (terms.type().hasBarrier()) return knockOut(terms, at.spot());
        if (terms.type() == ProductType.EXPRESS_CERTIFICATE) {
            return ExpressPricing.of(terms).map(express -> OptionalDouble.of(express.value(at))).orElse(OptionalDouble.empty());
        }
        return ProductParts.of(terms, interestYears).map(parts -> OptionalDouble.of(parts.value(at))).orElse(OptionalDouble.empty());
    }

    /** The value at several prices of the underlying at the same moment. */
    public static Optional<double[]> values(DerivativeTerms terms, PricingPoint at, double interestYears, double[] spots) {
        if (terms.type() == ProductType.EXPRESS_CERTIFICATE) return ExpressPricing.of(terms).map(express -> express.values(at, spots));
        double[] values = new double[spots.length];
        for (int i = 0; i < spots.length; i++) {
            OptionalDouble value = value(terms, at.at(spots[i]), interestYears);
            if (value.isEmpty()) return Optional.empty();
            values[i] = value.getAsDouble();
        }
        return Optional.of(values);
    }

    /** What a knock-out product is worth without its small premium: its distance to the strike, nothing beyond the barrier. */
    private static OptionalDouble knockOut(DerivativeTerms terms, double spot) {
        if (terms.strike() == null || terms.ratio() == null) return OptionalDouble.empty();
        boolean rising = terms.type() == ProductType.TURBO_LONG;
        if (terms.barrier() != null && (rising ? spot <= terms.barrier().doubleValue() : spot >= terms.barrier().doubleValue())) return OptionalDouble.of(0);
        double distance = rising ? spot - terms.strike().doubleValue() : terms.strike().doubleValue() - spot;
        return OptionalDouble.of(Math.max(0, distance) * terms.ratio().doubleValue());
    }

    /**
     * How a factor product grows while its underlying goes from one price to another: the constant
     * daily leverage multiplies the move, and every up and down on the way costs some of it.
     *
     * @param factor     daily leverage, negative for a product that gains when the underlying falls
     * @param change     later price divided by the earlier one
     * @param volatility annual volatility of the underlying on the way
     * @param rate       annual rate the borrowed part costs
     */
    public static double factorGrowth(double factor, double change, double volatility, double rate, double years) {
        if (change <= 0) return factor > 0 ? 0 : 1;
        double fluctuation = factor * (factor - 1) / 2 * volatility * volatility * years;
        return Math.pow(change, factor) * Math.exp(-fluctuation - (factor - 1) * rate * years);
    }
}
