package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.Valuation.Calibration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Put model figures next to the observed quote. Fit the volatility to the observed mid price where
 * a quote exists; otherwise use the given volatility. Fill only what the inputs allow and say what
 * is missing.
 */
final class Valuer {
    /** Volatilities outside this range are no plausible fit. */
    static final double MIN_PLAUSIBLE_VOLATILITY = 0.03;
    static final double MAX_PLAUSIBLE_VOLATILITY = 1.50;
    private static final double SCAN_FROM = 0.01;
    private static final double SCAN_TO = 3.00;
    private static final double SCAN_STEP = 0.01;

    private final ZoneId zone;

    Valuer(ZoneId zone) {
        this.zone = zone;
    }

    /**
     * The inputs a valuation and every scenario of the same product share.
     *
     * @param volatility the volatility the model runs with; {@code null} when none is usable
     * @param fitted     whether that volatility was fitted to the observed mid price
     * @param daysToValuation calendar days to the valuation date; {@code null} for products without one
     */
    record Basis(double underlying, Double volatility, boolean fitted, double rate, BigDecimal fxRate, LocalDate today,
                 Long daysToValuation, Optional<BigDecimal> mid) {
        double years(int afterDays) {
            return daysToValuation == null ? Double.POSITIVE_INFINITY : (daysToValuation - afterDays) / 365.0;
        }
    }

    /** Resolve the inputs; empty when the terms have no model or the underlying price is missing. */
    Optional<Basis> basis(DerivativeTerms terms, MarketInputs inputs, QuoteSnapshot observed, List<Finding> findings) {
        List<Finding> gaps = PricingModel.gaps(terms);
        findings.addAll(gaps);
        if (Finding.anyBlocks(gaps)) return Optional.empty();
        Optional<BigDecimal> spot = inputs.underlyingPrice().known().filter(value -> value.signum() > 0);
        if (spot.isEmpty()) {
            findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Kurs des Basiswerts fehlt."));
            return Optional.empty();
        }
        if (!inputs.underlyingPrice().quality().fresh()) {
            findings.add(Finding.warning(Finding.Codes.DATA_STALE, "Kurs des Basiswerts ist nicht aktuell (" + inputs.underlyingPrice().quality().label() + ")."));
        }
        BigDecimal fx = null;
        if (terms.needsFx()) {
            fx = inputs.fxRate().known().filter(value -> value.signum() > 0).orElse(null);
            if (fx == null) {
                findings.add(Finding.blocking(Finding.Codes.FX_MISSING, "Wechselkurs " + terms.underlyingCurrency() + " je "
                        + terms.settlementCurrency() + " fehlt; Beträge in " + terms.settlementCurrency() + " sind nicht berechenbar."));
            }
        }
        double rate = 0;
        if (PricingModel.needsVolatility(terms.type())) {
            if (inputs.interestRate().available()) {
                rate = inputs.interestRate().value().doubleValue();
            } else {
                findings.add(Finding.info(DerivativeCodes.RATE_ASSUMED_ZERO, "Kein Zins geliefert; gerechnet wird mit 0 %."));
            }
        }
        LocalDate today = inputs.at().atZone(zone).toLocalDate();
        Long days = terms.valuationDate() == null ? null : ChronoUnit.DAYS.between(today, terms.valuationDate());
        Optional<BigDecimal> mid = observed == null ? Optional.empty()
                : observed.bid().known().flatMap(bid -> observed.ask().known().map(ask -> bid.add(ask).divide(BigDecimal.valueOf(2))));
        Double given = inputs.volatility().known().filter(value -> value.signum() > 0).map(BigDecimal::doubleValue).orElse(null);
        Basis open = new Basis(spot.get().doubleValue(), given, false, rate, fx, today, days, mid);
        if (terms.needsFx() && fx == null) return Optional.of(open);
        if (!PricingModel.needsVolatility(terms.type()) || days == null || days <= 0 || mid.isEmpty() || mid.get().signum() <= 0) {
            return Optional.of(open);
        }
        OptionalDouble fitted = fit(terms, open, mid.get().doubleValue());
        if (fitted.isPresent() && fitted.getAsDouble() >= MIN_PLAUSIBLE_VOLATILITY && fitted.getAsDouble() <= MAX_PLAUSIBLE_VOLATILITY) {
            if (given != null && Math.abs(given - fitted.getAsDouble()) > 0.05) {
                findings.add(Finding.info(DerivativeCodes.VOLATILITY_DIFFERS, String.format(java.util.Locale.GERMANY,
                        "Gelieferte Volatilität %.1f %% weicht von der aus dem Kurs abgeleiteten %.1f %% ab; gerechnet wird mit der abgeleiteten.",
                        given * 100, fitted.getAsDouble() * 100)));
            }
            return Optional.of(new Basis(open.underlying(), fitted.getAsDouble(), true, rate, fx, today, days, mid));
        }
        findings.add(Finding.warning(DerivativeCodes.CALIBRATION_IMPLAUSIBLE, fitted.isPresent()
                ? String.format(java.util.Locale.GERMANY, "Der beobachtete Kurs verlangt eine unplausible Volatilität von %.0f %%.", fitted.getAsDouble() * 100)
                : "Der beobachtete Kurs lässt sich mit keiner Volatilität nachbilden."));
        return Optional.of(open);
    }

    /**
     * Find the lowest volatility that reproduces a price. A capped product is not monotone in the
     * volatility, so scan for the first crossing instead of assuming one.
     */
    private static OptionalDouble fit(DerivativeTerms terms, Basis basis, double price) {
        double years = basis.years(0);
        double previousVol = SCAN_FROM;
        OptionalDouble first = PricingModel.value(terms, basis.underlying(), previousVol, basis.rate(), basis.fxRate(), years);
        if (first.isEmpty()) return OptionalDouble.empty();
        double previous = first.getAsDouble() - price;
        for (double vol = SCAN_FROM + SCAN_STEP; vol <= SCAN_TO + 1e-9; vol += SCAN_STEP) {
            double current = PricingModel.value(terms, basis.underlying(), vol, basis.rate(), basis.fxRate(), years).orElse(Double.NaN) - price;
            if (previous == 0) return OptionalDouble.of(previousVol);
            if (previous * current <= 0) {
                double low = previousVol;
                double high = vol;
                for (int i = 0; i < 50; i++) {
                    double middle = (low + high) / 2;
                    double value = PricingModel.value(terms, basis.underlying(), middle, basis.rate(), basis.fxRate(), years).orElse(Double.NaN) - price;
                    if (previous * value <= 0) high = middle; else low = middle;
                }
                return OptionalDouble.of((low + high) / 2);
            }
            previous = current;
            previousVol = vol;
        }
        return OptionalDouble.empty();
    }

    Valuation value(DerivativeTerms terms, MarketInputs inputs, QuoteSnapshot observed) {
        List<Finding> findings = new ArrayList<>();
        Optional<Basis> resolved = basis(terms, inputs, observed, findings);
        String modelId = PricingModel.modelId(terms.type());
        if (resolved.isEmpty()) {
            Calibration calibration = Finding.contains(findings, Finding.Codes.DATA_MISSING) ? Calibration.INPUTS_MISSING : Calibration.NO_MODEL;
            return new Valuation(modelId, PricingModel.VERSION, calibration, null, null, null, null, null, null, null, null, null, findings);
        }
        Basis basis = resolved.get();
        if (terms.needsFx() && basis.fxRate() == null) {
            return new Valuation(modelId, PricingModel.VERSION, Calibration.INPUTS_MISSING, null, null, null, null, null, null, null, null, null, findings);
        }
        Optional<BigDecimal> intrinsic = PricingModel.payout(terms, inputs.underlyingPrice().value(), basis.fxRate());
        Optional<BigDecimal> maxPayout = PricingModel.maxPayout(terms, basis.fxRate());
        Optional<BigDecimal> ask = observed == null ? Optional.empty() : observed.ask().known();
        Optional<BigDecimal> breakEven = ask.flatMap(price -> PricingModel.breakEven(terms, price, basis.fxRate()))
                .map(level -> level.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros());
        if (ask.isPresent() && maxPayout.isPresent() && ask.get().compareTo(maxPayout.get()) >= 0) {
            findings.add(Finding.warning(DerivativeCodes.ASK_ABOVE_MAX_PAYOUT,
                    "Der Briefkurs liegt nicht unter der höchsten Auszahlung; ein Kauf kann sich bis zum Bewertungstag nicht auszahlen."));
        }

        boolean needsVol = PricingModel.needsVolatility(terms.type());
        boolean expired = basis.daysToValuation() != null && basis.daysToValuation() <= 0;
        if (needsVol && !expired && basis.volatility() == null) {
            boolean implausible = Finding.contains(findings, DerivativeCodes.CALIBRATION_IMPLAUSIBLE);
            if (!implausible) findings.add(Finding.warning(Finding.Codes.VOLATILITY_MISSING, "Keine Volatilität: Modellwert, Delta und Omega entfallen."));
            return new Valuation(modelId, PricingModel.VERSION, implausible ? Calibration.IMPLAUSIBLE : Calibration.INPUTS_MISSING,
                    null, intrinsic, null, null, null, null, breakEven, maxPayout, null, findings);
        }

        OptionalDouble model = PricingModel.value(terms, basis.underlying(), basis.volatility(), basis.rate(), basis.fxRate(), basis.years(0));
        if (model.isEmpty()) {
            return new Valuation(modelId, PricingModel.VERSION, Calibration.INPUTS_MISSING, null, intrinsic, null, null, null, null,
                    breakEven, maxPayout, null, findings);
        }
        double value = model.getAsDouble();
        double bump = basis.underlying() * 0.001;
        double up = PricingModel.value(terms, basis.underlying() + bump, basis.volatility(), basis.rate(), basis.fxRate(), basis.years(0)).orElse(value);
        double down = PricingModel.value(terms, basis.underlying() - bump, basis.volatility(), basis.rate(), basis.fxRate(), basis.years(0)).orElse(value);
        double delta = (up - down) / (2 * bump);
        Optional<BigDecimal> omega = value > 1e-9 ? Optional.of(round(delta * basis.underlying() / value, 2)) : Optional.empty();
        Optional<BigDecimal> deviation = basis.mid().map(mid -> round(value - mid.doubleValue(), 4));

        Calibration calibration;
        if (basis.mid().isEmpty()) {
            calibration = Calibration.UNCALIBRATED;
        } else if (basis.fitted()) {
            calibration = Calibration.CALIBRATED;
        } else if (Finding.contains(findings, DerivativeCodes.CALIBRATION_IMPLAUSIBLE)) {
            calibration = Calibration.IMPLAUSIBLE;
        } else {
            // Compare a product valued without a fit (knock-out, underlying, expired) directly with its quote.
            double mid = basis.mid().get().doubleValue();
            double tolerance = Math.max(observed.spread().map(BigDecimal::doubleValue).orElse(0.0), 0.05 * mid);
            calibration = Math.abs(value - mid) <= tolerance ? Calibration.CALIBRATED : Calibration.IMPLAUSIBLE;
            if (calibration == Calibration.IMPLAUSIBLE) {
                findings.add(Finding.warning(DerivativeCodes.MODEL_DEVIATES, String.format(java.util.Locale.GERMANY,
                        "Modellwert %.4f weicht deutlich vom beobachteten Mittelkurs %.4f ab.", value, mid)));
            }
        }
        Optional<BigDecimal> implied = basis.fitted() ? Optional.of(round(basis.volatility(), 4)) : Optional.empty();
        BigDecimal modelValue = round(value, 4);
        return new Valuation(modelId, PricingModel.VERSION, calibration, Optional.of(modelValue), intrinsic,
                intrinsic.map(inner -> modelValue.subtract(inner).max(BigDecimal.ZERO)), Optional.of(round(delta, 6)), omega, implied,
                breakEven, maxPayout, deviation, findings);
    }

    static BigDecimal round(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP);
    }
}
