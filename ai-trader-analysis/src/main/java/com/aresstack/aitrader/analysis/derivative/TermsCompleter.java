package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.pricing.PricingPoint;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.OptionalDouble;

/**
 * Finder rows of certificates often leave out how much of the underlying one piece stands for, or
 * its nominal. Both follow from the price: compare it with what the product would cost for one
 * whole unit and take the round number closest to the quotient. The term stays marked as
 * unverified until a master data page confirms it.
 */
final class TermsCompleter {
    private TermsCompleter() {
    }

    static DerivativeTerms complete(DerivativeTerms terms, BigDecimal price, MarketInputs inputs) {
        if (price == null || price.signum() <= 0 || !inputs.underlyingPrice().available()) return terms;
        ProductType type = terms.type();
        if (ProductPricing.inSettlementCurrency(type)) {
            if (terms.certificate().nominal() != null) return terms;
            CertificateTerms certificate = terms.certificate().withNominal(decade(price.doubleValue()));
            java.util.Set<String> open = new java.util.LinkedHashSet<>(terms.unverified());
            open.add("nominal");
            return new DerivativeTerms(terms.product(), type, terms.underlying(), terms.underlyingCurrency(), terms.settlementCurrency(), terms.strike(),
                    terms.cap(), terms.barrier(), terms.ratio(), terms.valuationDate(), terms.maturity(), terms.minimumAmount(), terms.quanto(),
                    terms.adjusted(), terms.issuer(), open, terms.source(), terms.collectedAt(), certificate);
        }
        if (terms.ratio() != null || type == ProductType.UNKNOWN || type == ProductType.OTHER_CERTIFICATE) return terms;
        double spot = inputs.underlyingPrice().value().doubleValue();
        double volatility = inputs.volatility().known().map(BigDecimal::doubleValue).filter(value -> value > 0).orElse(FittedCurve.ASSUMED_VOLATILITY);
        LocalDate today = LocalDate.ofInstant(inputs.at(), ZoneOffset.UTC);
        double years = terms.valuationDate() == null ? 0 : Math.max(0, ChronoUnit.DAYS.between(today, terms.valuationDate())) / 365.0;
        DerivativeTerms whole = terms.withConcludedRatio(BigDecimal.ONE);
        OptionalDouble unit = ProductPricing.value(whole, new PricingPoint(spot, 0, volatility, 0, years, false, today), years);
        if (unit.isEmpty() || unit.getAsDouble() <= 0) return terms;
        double fx = terms.needsFx() ? inputs.fxRate().known().map(BigDecimal::doubleValue).orElse(1.0) : 1;
        double quotient = price.doubleValue() * fx / unit.getAsDouble();
        BigDecimal round = decade(quotient);
        boolean close = Math.abs(Math.log10(quotient / round.doubleValue())) < 0.15;
        return terms.withConcludedRatio(close ? round : BigDecimal.valueOf(quotient).round(new MathContext(6, RoundingMode.HALF_UP)).stripTrailingZeros());
    }

    /** The power of ten closest to a number, e.g. 100 for 87 and 0.01 for 0.0114. */
    private static BigDecimal decade(double value) {
        return BigDecimal.ONE.scaleByPowerOfTen((int) Math.round(Math.log10(value))).stripTrailingZeros();
    }
}
