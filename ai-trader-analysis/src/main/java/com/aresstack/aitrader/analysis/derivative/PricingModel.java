package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The verified models: payout at the valuation date and value before it, per piece in the
 * settlement currency. Classic and discount warrants use Black-Scholes without dividends, knock-out
 * products their intrinsic value. Refuse every product whose terms the model does not cover.
 */
final class PricingModel {
    static final String VERSION = "derivative-1.1.0";
    private static final MathContext MC = MathContext.DECIMAL64;

    private PricingModel() {
    }

    static String modelId(ProductType type) {
        return switch (type) {
            case CLASSIC_CALL, CLASSIC_PUT -> "black-scholes";
            case DISCOUNT_CALL, DISCOUNT_PUT -> "black-scholes-spread";
            case TURBO_LONG, TURBO_SHORT -> "knock-out-intrinsic";
            case UNDERLYING -> "underlying";
            default -> "";
        };
    }

    /** Explain why no verified model values the terms; warnings do not stop a valuation. */
    static List<Finding> gaps(DerivativeTerms terms) {
        List<Finding> findings = new ArrayList<>();
        ProductType type = terms.type();
        if (type == ProductType.UNKNOWN || type == ProductType.OTHER_CERTIFICATE) {
            findings.add(Finding.blocking(Finding.Codes.NO_VERIFIED_MODEL,
                    "Für die Produktart „" + type.label() + "“ gibt es kein geprüftes Bewertungsmodell."));
            return findings;
        }
        if (terms.quanto()) {
            findings.add(Finding.blocking(DerivativeCodes.QUANTO, "Währungsgesichertes Produkt (Quanto): kein geprüftes Modell."));
        }
        if (terms.adjusted()) {
            findings.add(Finding.blocking(DerivativeCodes.ADJUSTED,
                    "Die Bedingungen wurden angepasst (Kapitalmaßnahme oder Emittent): erst nach neuer Stammdatenlesung bewertbar."));
        }
        if (type != ProductType.UNDERLYING) {
            if (terms.strike() == null) findings.add(missing("Basispreis"));
            if (terms.ratio() == null || terms.ratio().signum() <= 0) findings.add(missing("Bezugsverhältnis"));
        }
        if (type.capped()) {
            if (terms.cap() == null) {
                findings.add(missing("Cap"));
            } else if (terms.strike() != null) {
                int order = terms.cap().compareTo(terms.strike());
                if (type == ProductType.DISCOUNT_CALL && order <= 0 || type == ProductType.DISCOUNT_PUT && order >= 0) {
                    findings.add(Finding.blocking(DerivativeCodes.TERMS_INCOMPLETE, "Cap und Basispreis passen nicht zur Produktart."));
                }
            }
        }
        if (type.hasBarrier() && terms.barrier() == null) findings.add(missing("Knock-Out-Barriere"));
        if (needsDate(type) && terms.valuationDate() == null) findings.add(missing("Bewertungstag"));
        if (!terms.unverified().isEmpty()) {
            findings.add(Finding.warning(DerivativeCodes.TERMS_UNVERIFIED,
                    "Nicht bestätigte Stammdaten: " + String.join(", ", terms.unverified()) + "."));
        }
        if (type.hasBarrier()) {
            findings.add(Finding.info(DerivativeCodes.MODEL_APPROXIMATION,
                    "Knock-Out-Produkte werden mit dem inneren Wert gerechnet; Aufgeld, Finanzierungskosten und Kurslücken fehlen."));
        }
        return findings;
    }

    static boolean needsDate(ProductType type) {
        return type == ProductType.CLASSIC_CALL || type == ProductType.CLASSIC_PUT || type.capped();
    }

    static boolean needsVolatility(ProductType type) {
        return needsDate(type);
    }

    private static Finding missing(String term) {
        return Finding.blocking(DerivativeCodes.TERMS_INCOMPLETE, term + " fehlt in den Stammdaten.");
    }

    /** Whether the underlying price lies at or beyond the barrier of a knock-out product. */
    static boolean knockedOut(DerivativeTerms terms, BigDecimal underlying) {
        if (!terms.type().hasBarrier() || terms.barrier() == null) return false;
        return terms.type() == ProductType.TURBO_LONG ? underlying.compareTo(terms.barrier()) <= 0
                : underlying.compareTo(terms.barrier()) >= 0;
    }

    /** What a knocked-out product still pays per piece: the contractual minimum, otherwise nothing. */
    static BigDecimal knockOutAmount(DerivativeTerms terms) {
        return terms.minimumAmount() == null ? BigDecimal.ZERO : terms.minimumAmount().amount();
    }

    /**
     * Calculate the payout per piece at the valuation date. Divide an amount in the underlying
     * currency by the exchange rate; never convert the minimum amount, which is already stated in
     * the settlement currency. Empty when the exchange rate is needed but missing.
     */
    static Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlying, BigDecimal fxRate) {
        if (underlying == null) return Optional.empty();
        if (terms.needsFx() && (fxRate == null || fxRate.signum() <= 0)) return Optional.empty();
        if (knockedOut(terms, underlying)) return Optional.of(knockOutAmount(terms));
        BigDecimal perUnderlying = switch (terms.type()) {
            case CLASSIC_CALL, TURBO_LONG -> underlying.subtract(terms.strike());
            case CLASSIC_PUT, TURBO_SHORT -> terms.strike().subtract(underlying);
            case DISCOUNT_CALL -> underlying.min(terms.cap()).subtract(terms.strike());
            case DISCOUNT_PUT -> terms.strike().subtract(underlying.max(terms.cap()));
            case UNDERLYING -> underlying;
            default -> null;
        };
        if (perUnderlying == null) return Optional.empty();
        BigDecimal ratio = terms.type() == ProductType.UNDERLYING && terms.ratio() == null ? BigDecimal.ONE : terms.ratio();
        BigDecimal amount = perUnderlying.max(BigDecimal.ZERO).multiply(ratio);
        if (terms.needsFx()) amount = amount.divide(fxRate, MC);
        if (terms.minimumAmount() != null && terms.type() != ProductType.UNDERLYING) amount = amount.max(terms.minimumAmount().amount());
        return Optional.of(amount.setScale(Math.min(Math.max(amount.scale(), 0), 10), RoundingMode.HALF_UP).stripTrailingZeros());
    }

    /** The highest payout the terms allow per piece; empty for products without an upper limit. */
    static Optional<BigDecimal> maxPayout(DerivativeTerms terms, BigDecimal fxRate) {
        return switch (terms.type()) {
            case DISCOUNT_CALL, DISCOUNT_PUT -> payout(terms, terms.cap(), fxRate);
            case CLASSIC_PUT -> payout(terms, BigDecimal.ZERO, fxRate);
            default -> Optional.empty();
        };
    }

    /**
     * Calculate the model value per piece before the valuation date. Empty when an input the model
     * needs is missing. At or after the valuation date the payout is the value.
     *
     * @param volatility annual volatility; ignored by knock-out products and the underlying
     * @param years      time to the valuation date in years
     */
    static OptionalDouble value(DerivativeTerms terms, double underlying, Double volatility, double rate, BigDecimal fxRate, double years) {
        ProductType type = terms.type();
        if (terms.needsFx() && (fxRate == null || fxRate.signum() <= 0)) return OptionalDouble.empty();
        BigDecimal spot = BigDecimal.valueOf(underlying);
        if (!needsVolatility(type) || years <= 0) {
            return payout(terms, spot, fxRate).map(value -> OptionalDouble.of(value.doubleValue())).orElse(OptionalDouble.empty());
        }
        if (volatility == null || volatility <= 0) return OptionalDouble.empty();
        double strike = terms.strike().doubleValue();
        double perUnderlying = switch (type) {
            case CLASSIC_CALL -> BlackScholes.call(underlying, strike, volatility, rate, years);
            case CLASSIC_PUT -> BlackScholes.put(underlying, strike, volatility, rate, years);
            case DISCOUNT_CALL -> BlackScholes.call(underlying, strike, volatility, rate, years)
                    - BlackScholes.call(underlying, terms.cap().doubleValue(), volatility, rate, years);
            case DISCOUNT_PUT -> BlackScholes.put(underlying, strike, volatility, rate, years)
                    - BlackScholes.put(underlying, terms.cap().doubleValue(), volatility, rate, years);
            default -> Double.NaN;
        };
        if (Double.isNaN(perUnderlying)) return OptionalDouble.empty();
        double amount = Math.max(0, perUnderlying) * terms.ratio().doubleValue();
        if (terms.needsFx()) amount /= fxRate.doubleValue();
        return OptionalDouble.of(amount);
    }

    /** Find the underlying price at the valuation date at which the payout equals a price paid per piece. */
    static Optional<BigDecimal> breakEven(DerivativeTerms terms, BigDecimal paid, BigDecimal fxRate) {
        if (paid == null || terms.strike() == null || terms.ratio() == null) return Optional.empty();
        if (terms.needsFx() && (fxRate == null || fxRate.signum() <= 0)) return Optional.empty();
        BigDecimal inUnderlying = terms.needsFx() ? paid.multiply(fxRate) : paid;
        BigDecimal distance = inUnderlying.divide(terms.ratio(), MC);
        return switch (terms.type()) {
            case CLASSIC_CALL, TURBO_LONG -> Optional.of(terms.strike().add(distance));
            case DISCOUNT_CALL -> Optional.of(terms.strike().add(distance)).filter(level -> level.compareTo(terms.cap()) <= 0);
            case CLASSIC_PUT, TURBO_SHORT -> Optional.of(terms.strike().subtract(distance)).filter(level -> level.signum() >= 0);
            case DISCOUNT_PUT -> Optional.of(terms.strike().subtract(distance)).filter(level -> level.compareTo(terms.cap()) >= 0);
            default -> Optional.empty();
        };
    }
}
