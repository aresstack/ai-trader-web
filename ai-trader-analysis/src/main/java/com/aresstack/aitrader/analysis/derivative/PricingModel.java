package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.pricing.PricingPoint;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The verified models: payout at the valuation date and value before it, per piece in the
 * settlement currency. The calculation itself lies in the core
 * ({@link ProductPricing}); here currencies, the contractual minimum and the refusal of
 * incomplete terms are added. Refuse every product whose terms the model does not cover.
 */
final class PricingModel {
    static final String VERSION = "derivative-1.2.0";
    private static final MathContext MC = MathContext.DECIMAL64;
    /** Prices looked at when the break-even has to be searched: this many times today's strike. */
    private static final double SEARCH_REACH = 4;

    private PricingModel() {
    }

    static String modelId(ProductType type) {
        return switch (type) {
            case CLASSIC_CALL, CLASSIC_PUT -> "black-scholes";
            case DISCOUNT_CALL, DISCOUNT_PUT, DISCOUNT_CERTIFICATE, OUTPERFORMANCE_CERTIFICATE, RANGE_CERTIFICATE, REVERSE_CONVERTIBLE,
                 CAPITAL_PROTECTION -> "black-scholes-spread";
            case BONUS_CERTIFICATE, REVERSE_BONUS_CERTIFICATE -> "black-scholes-barrier";
            case EXPRESS_CERTIFICATE -> "observation-days-grid";
            case TURBO_LONG, TURBO_SHORT -> "knock-out-intrinsic";
            case FACTOR_LONG, FACTOR_SHORT -> "constant-leverage";
            case INDEX_CERTIFICATE, BASKET_CERTIFICATE -> "one-to-one";
            case UNDERLYING -> "underlying";
            case OTHER_CERTIFICATE, UNKNOWN -> "";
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
        if (terms.quanto() && !ProductPricing.inSettlementCurrency(type)) {
            findings.add(Finding.blocking(DerivativeCodes.QUANTO, "Währungsgesichertes Produkt (Quanto): kein geprüftes Modell."));
        }
        if (terms.adjusted()) {
            findings.add(Finding.blocking(DerivativeCodes.ADJUSTED,
                    "Die Bedingungen wurden angepasst (Kapitalmaßnahme oder Emittent): erst nach neuer Stammdatenlesung bewertbar."));
        }
        CertificateTerms more = terms.certificate();
        if (needsStrike(type) && terms.strike() == null) {
            findings.add(missing(type == ProductType.REVERSE_BONUS_CERTIFICATE ? "Reverselevel" : type == ProductType.EXPRESS_CERTIFICATE ? "Startwert" : "Basispreis"));
        }
        if (needsRatio(type) && (terms.ratio() == null || terms.ratio().signum() <= 0)) findings.add(missing("Bezugsverhältnis"));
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
        switch (type) {
            case DISCOUNT_CERTIFICATE, RANGE_CERTIFICATE -> {
                if (terms.cap() == null) findings.add(missing("Cap"));
            }
            case BONUS_CERTIFICATE, REVERSE_BONUS_CERTIFICATE -> {
                if (more.bonusLevel() == null) findings.add(missing("Bonuslevel"));
                if (terms.barrier() == null) findings.add(missing("Barriere"));
                if (more.barrierTouched() == null) {
                    findings.add(Finding.info(DerivativeCodes.BARRIER_ASSUMED, "Ob die Barriere schon berührt wurde, sagt die Quelle nicht; gerechnet wird mit unberührter Barriere."));
                }
            }
            case OUTPERFORMANCE_CERTIFICATE -> {
                if (more.participation() == null) findings.add(missing("Partizipation"));
            }
            case REVERSE_CONVERTIBLE, CAPITAL_PROTECTION -> {
                if (more.nominal() == null) findings.add(missing("Nennwert"));
            }
            case EXPRESS_CERTIFICATE -> {
                if (more.nominal() == null) findings.add(missing("Nennwert"));
                if (more.coupon() == null) findings.add(missing("Zins je Jahr"));
                if (terms.barrier() == null) findings.add(missing("Barriere"));
            }
            case FACTOR_LONG, FACTOR_SHORT -> {
                if (more.factor() == null || more.factor().signum() <= 0) findings.add(missing("Faktor"));
                findings.add(Finding.info(DerivativeCodes.MODEL_APPROXIMATION,
                        "Faktor-Produkte: Jedes Auf und Ab kostet. Gerechnet wird mit gleichbleibender Schwankung bis zum Tag; Kurssprünge über Nacht fehlen."));
            }
            default -> {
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
                    "Knock-Out-Produkte werden mit dem inneren Wert gerechnet, dazu kommt das heutige Aufgeld. Finanzierungskosten sind geschätzt; Kurslücken fehlen."));
        }
        return findings;
    }

    private static boolean needsStrike(ProductType type) {
        return switch (type) {
            case UNDERLYING, DISCOUNT_CERTIFICATE, BONUS_CERTIFICATE, INDEX_CERTIFICATE, BASKET_CERTIFICATE, FACTOR_LONG, FACTOR_SHORT -> false;
            default -> true;
        };
    }

    /** Products described by a nominal and products that only follow a move need no ratio. */
    private static boolean needsRatio(ProductType type) {
        return switch (type) {
            case UNDERLYING, INDEX_CERTIFICATE, BASKET_CERTIFICATE, FACTOR_LONG, FACTOR_SHORT -> false;
            default -> !ProductPricing.inSettlementCurrency(type);
        };
    }

    static boolean needsDate(ProductType type) {
        return ProductPricing.needsVolatility(type);
    }

    static boolean needsVolatility(ProductType type) {
        return ProductPricing.needsVolatility(type);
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

    /** Whether the terms make the payout depend on what happened before the last day, and that is not known. */
    static boolean dependsOnTheWay(DerivativeTerms terms) {
        boolean watched = switch (terms.type()) {
            case BONUS_CERTIFICATE, REVERSE_BONUS_CERTIFICATE -> true;
            case REVERSE_CONVERTIBLE -> terms.barrier() != null && !terms.certificate().barrierAtEnd();
            case EXPRESS_CERTIFICATE -> true;
            default -> false;
        };
        return watched && terms.certificate().barrierTouched() == null;
    }

    static Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlying, BigDecimal fxRate) {
        return payout(terms, underlying, fxRate, false, 0);
    }

    /**
     * Calculate the payout per piece at the valuation date. Divide an amount in the underlying
     * currency by the exchange rate; never convert the minimum amount, which is already stated in
     * the settlement currency. Empty when the exchange rate is needed but missing.
     *
     * @param touched       whether a barrier was touched on the way there
     * @param interestYears years the interest of a bond counts for; zero for the repayment alone
     */
    static Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlying, BigDecimal fxRate, boolean touched, double interestYears) {
        if (underlying == null) return Optional.empty();
        boolean convert = converts(terms);
        if (convert && (fxRate == null || fxRate.signum() <= 0)) return Optional.empty();
        if (knockedOut(terms, underlying)) return Optional.of(knockOutAmount(terms));
        BigDecimal perUnderlying = switch (terms.type()) {
            case CLASSIC_CALL, TURBO_LONG -> underlying.subtract(terms.strike());
            case CLASSIC_PUT, TURBO_SHORT -> terms.strike().subtract(underlying);
            case DISCOUNT_CALL -> underlying.min(terms.cap()).subtract(terms.strike());
            case DISCOUNT_PUT -> terms.strike().subtract(underlying.max(terms.cap()));
            case UNDERLYING -> underlying;
            default -> null;
        };
        BigDecimal amount;
        if (perUnderlying != null) {
            BigDecimal ratio = terms.type() == ProductType.UNDERLYING && terms.ratio() == null ? BigDecimal.ONE : terms.ratio();
            amount = perUnderlying.max(BigDecimal.ZERO).multiply(ratio);
        } else {
            OptionalDouble paid = ProductPricing.payout(terms, underlying.doubleValue(), touched, interestYears,
                    terms.valuationDate() == null ? null : terms.valuationDate().minusDays(Math.round(interestYears * 365)));
            if (paid.isEmpty()) return Optional.empty();
            amount = BigDecimal.valueOf(paid.getAsDouble()).setScale(8, RoundingMode.HALF_UP);
        }
        if (convert) amount = amount.divide(fxRate, MC);
        if (terms.minimumAmount() != null && terms.type() != ProductType.UNDERLYING) amount = amount.max(terms.minimumAmount().amount());
        return Optional.of(amount.setScale(Math.min(Math.max(amount.scale(), 0), 10), RoundingMode.HALF_UP).stripTrailingZeros());
    }

    /** Whether amounts of the model have to be converted; a nominal is in the settlement currency already. */
    static boolean converts(DerivativeTerms terms) {
        return terms.needsFx() && !ProductPricing.inSettlementCurrency(terms.type());
    }

    /** The highest payout the terms allow per piece; empty for products without an upper limit. */
    static Optional<BigDecimal> maxPayout(DerivativeTerms terms, BigDecimal fxRate) {
        return switch (terms.type()) {
            case DISCOUNT_CALL, DISCOUNT_PUT, DISCOUNT_CERTIFICATE, RANGE_CERTIFICATE -> payout(terms, terms.cap(), fxRate);
            case BONUS_CERTIFICATE, OUTPERFORMANCE_CERTIFICATE, CAPITAL_PROTECTION, REVERSE_BONUS_CERTIFICATE ->
                    terms.cap() == null ? Optional.empty() : payout(terms, terms.cap(), fxRate);
            case REVERSE_CONVERTIBLE -> payout(terms, terms.strike(), fxRate);
            case EXPRESS_CERTIFICATE -> payout(terms, terms.strike().max(terms.barrier()), fxRate);
            case CLASSIC_PUT -> payout(terms, BigDecimal.ZERO, fxRate);
            default -> Optional.empty();
        };
    }

    /**
     * Calculate the model value per piece before the valuation date. Empty when an input the model
     * needs is missing. At or after the valuation date the payout is the value.
     *
     * @param at volatility is ignored by knock-out products and the underlying
     */
    static OptionalDouble value(DerivativeTerms terms, PricingPoint at, BigDecimal fxRate, double interestYears) {
        ProductType type = terms.type();
        boolean convert = converts(terms);
        if (convert && (fxRate == null || fxRate.signum() <= 0)) return OptionalDouble.empty();
        if (!needsVolatility(type) || at.years() <= 0) {
            return payout(terms, BigDecimal.valueOf(at.spot()), fxRate, at.touched(), interestYears)
                    .map(value -> OptionalDouble.of(value.doubleValue())).orElse(OptionalDouble.empty());
        }
        if (!(at.volatility() > 0)) return OptionalDouble.empty();
        OptionalDouble value = ProductPricing.value(terms, at, interestYears);
        if (value.isEmpty() || Double.isNaN(value.getAsDouble())) return OptionalDouble.empty();
        double amount = Math.max(0, value.getAsDouble());
        return OptionalDouble.of(convert ? amount / fxRate.doubleValue() : amount);
    }

    /**
     * Find the underlying price at the valuation date at which the payout equals a price paid per
     * piece. For certificates it is searched on the payout itself, with the barrier unharmed.
     *
     * @param interestYears years the interest of a bond counts for
     */
    static Optional<BigDecimal> breakEven(DerivativeTerms terms, BigDecimal paid, BigDecimal fxRate, double interestYears) {
        if (paid == null) return Optional.empty();
        boolean convert = converts(terms);
        if (convert && (fxRate == null || fxRate.signum() <= 0)) return Optional.empty();
        if (terms.strike() != null && terms.ratio() != null && terms.ratio().signum() > 0) {
            BigDecimal inUnderlying = convert ? paid.multiply(fxRate) : paid;
            BigDecimal distance = inUnderlying.divide(terms.ratio(), MC);
            switch (terms.type()) {
                case CLASSIC_CALL, TURBO_LONG -> {
                    return Optional.of(terms.strike().add(distance));
                }
                case DISCOUNT_CALL -> {
                    return Optional.of(terms.strike().add(distance)).filter(level -> level.compareTo(terms.cap()) <= 0);
                }
                case CLASSIC_PUT, TURBO_SHORT -> {
                    return Optional.of(terms.strike().subtract(distance)).filter(level -> level.signum() >= 0);
                }
                case DISCOUNT_PUT -> {
                    return Optional.of(terms.strike().subtract(distance)).filter(level -> level.compareTo(terms.cap()) >= 0);
                }
                default -> {
                }
            }
        }
        if (!needsDate(terms.type())) return Optional.empty();
        BigDecimal reference = java.util.stream.Stream.of(terms.strike(), terms.cap(), terms.certificate().bonusLevel(), terms.barrier())
                .filter(java.util.Objects::nonNull).max(BigDecimal::compareTo).orElse(null);
        if (reference == null) return Optional.empty();
        boolean rising = terms.type().gainsWhenUnderlyingRises();
        double top = reference.doubleValue() * SEARCH_REACH;
        int steps = 4000;
        double previous = rising ? 0 : top;
        for (int i = 1; i <= steps; i++) {
            double level = rising ? top * i / steps : top * (steps - i) / steps;
            if (pays(terms, level, fxRate, interestYears, paid)) {
                double fails = previous;
                double holds = level;
                for (int j = 0; j < 40; j++) {
                    double middle = (fails + holds) / 2;
                    if (pays(terms, middle, fxRate, interestYears, paid)) holds = middle; else fails = middle;
                }
                return Optional.of(BigDecimal.valueOf(holds).setScale(6, RoundingMode.HALF_UP));
            }
            previous = level;
        }
        return Optional.empty();
    }

    private static boolean pays(DerivativeTerms terms, double level, BigDecimal fxRate, double interestYears, BigDecimal paid) {
        return payout(terms, BigDecimal.valueOf(Math.max(level, 1e-9)), fxRate, false, interestYears).map(amount -> amount.compareTo(paid) >= 0).orElse(false);
    }
}
