package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.application.trading.derivative.CarrySupply;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.derivative.DividendOutlook;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.Valuation.Calibration;
import com.aresstack.aitrader.domain.trading.derivative.pricing.PricingPoint;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Function;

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
    /** An express certificate costs far more work per value; a coarser search finds the same volatility. */
    private static final double SCAN_STEP_EXPRESS = 0.04;
    /** What issuers add to the interest rate for endless knock-out products, per year; a usual figure, not a term. */
    static final double FINANCING_MARGIN = 0.025;

    /** Curves kept at most; a hit list of express certificates has twenty. */
    private static final int KEPT = 200;

    /** A curve with what was noticed while it was fitted. */
    private record Kept(Optional<FittedCurve> curve, List<Finding> findings) {
    }

    private final ZoneId zone;
    private final CarrySupply carry;
    private final Map<FittedCurve.Quoted, Kept> curves = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<FittedCurve.Quoted, Kept> eldest) {
            return size() > KEPT;
        }
    };

    Valuer(ZoneId zone, CarrySupply carry) {
        this.zone = zone;
        this.carry = carry;
    }

    /**
     * The curve of an express certificate, whose fit takes as long as that of a hundred other products: made once
     * for a quote, it answers for every further target and day.
     */
    Optional<FittedCurve> kept(FittedCurve.Quoted quoted, Function<List<Finding>, Optional<FittedCurve>> fit, List<Finding> findings) {
        Kept kept;
        synchronized (curves) {
            kept = curves.get(quoted);
        }
        if (kept == null) {
            List<Finding> noticed = new ArrayList<>();
            kept = new Kept(fit.apply(noticed), List.copyOf(noticed));
            synchronized (curves) {
                curves.put(quoted, kept);
            }
        }
        findings.addAll(kept.findings());
        return kept.curve();
    }

    /**
     * The inputs a valuation and every scenario of the same product share.
     *
     * @param volatility the volatility the model runs with; {@code null} when none is usable
     * @param fitted     whether that volatility was fitted to the observed mid price
     * @param daysToValuation calendar days to the valuation date; {@code null} for products without one
     * @param dividends  what the underlying is expected to pay until the valuation date
     * @param premium    what a knock-out product costs above its intrinsic value today
     */
    record Basis(double underlying, Double volatility, boolean fitted, double rate, BigDecimal fxRate, LocalDate today,
                 Long daysToValuation, Optional<BigDecimal> mid, DividendOutlook dividends, double premium) {
        double years(int afterDays) {
            return daysToValuation == null ? Double.POSITIVE_INFINITY : (daysToValuation - afterDays) / 365.0;
        }

        /** Years the interest of a bond bought today counts for. */
        double interestYears() {
            return daysToValuation == null ? 0 : Math.max(0, daysToValuation) / 365.0;
        }

        Basis with(Double newVolatility, boolean nowFitted) {
            return new Basis(underlying, newVolatility, nowFitted, rate, fxRate, today, daysToValuation, mid, dividends, premium);
        }

        Basis withPremium(double value) {
            return new Basis(underlying, volatility, fitted, rate, fxRate, today, daysToValuation, mid, dividends, value);
        }

        /**
         * The underlying price less the dividends an option holder does not receive: the present
         * value of every payment with ex-day after {@code afterDays} up to the valuation date, or the
         * price discounted with the dividend yield. Never below a tenth of a percent of the price.
         */
        double withoutDividends(double price, int afterDays) {
            if (daysToValuation == null || dividends == null) return price;
            double adjusted = price;
            if (dividends.yield() != null) {
                adjusted = price * Math.exp(-dividends.yield().doubleValue() * Math.max(0, years(afterDays)));
            }
            for (DividendOutlook.Payment payment : dividends.payments()) {
                long exAfter = ChronoUnit.DAYS.between(today, payment.exDay());
                if (exAfter <= afterDays || exAfter > daysToValuation) continue;
                adjusted -= payment.amount().doubleValue() * Math.exp(-rate * (exAfter - afterDays) / 365.0);
            }
            return Math.max(adjusted, price * 0.001);
        }
    }

    static OptionalDouble model(DerivativeTerms terms, Basis basis, double underlying, Double volatility, BigDecimal fxRate, int afterDays) {
        return model(terms, basis, underlying, volatility, fxRate, afterDays, false);
    }

    /**
     * Calculate the model value of one piece {@code afterDays} from now at an underlying price.
     * Dividends until the valuation date count as a yield the holder does not receive. Products
     * that only follow a move start from the observed price.
     *
     * @param touched whether the barrier of a bonus or a protection was touched before
     */
    static OptionalDouble model(DerivativeTerms terms, Basis basis, double underlying, Double volatility, BigDecimal fxRate, int afterDays, boolean touched) {
        double years = basis.years(afterDays);
        switch (terms.type()) {
            case FACTOR_LONG, FACTOR_SHORT -> {
                if (basis.mid().isEmpty()) return OptionalDouble.empty();
                double factor = terms.certificate().factor().doubleValue() * (terms.type() == ProductType.FACTOR_LONG ? 1 : -1);
                return OptionalDouble.of(basis.mid().get().doubleValue() * ProductPricing.factorGrowth(factor, underlying / basis.underlying(),
                        volatility == null ? 0 : volatility, basis.rate(), afterDays / 365.0));
            }
            case INDEX_CERTIFICATE, BASKET_CERTIFICATE -> {
                if (basis.mid().isPresent()) {
                    double currency = terms.needsFx() && basis.fxRate() != null && fxRate != null ? basis.fxRate().doubleValue() / fxRate.doubleValue() : 1;
                    return OptionalDouble.of(basis.mid().get().doubleValue() * underlying / basis.underlying() * currency);
                }
                return terms.ratio() == null ? OptionalDouble.empty()
                        : PricingModel.value(terms, point(basis, underlying, 0, 0, volatility, touched, afterDays), fxRate, 0);
            }
            case TURBO_LONG, TURBO_SHORT -> {
                return knockOut(terms, basis, underlying, fxRate, afterDays);
            }
            default -> {
                double yield = 0;
                if (PricingModel.needsVolatility(terms.type()) && years > 0) {
                    double held = basis.withoutDividends(underlying, afterDays);
                    yield = held >= underlying ? 0 : Math.log(underlying / held) / years;
                }
                return PricingModel.value(terms, point(basis, underlying, yield, years, volatility, touched, afterDays), fxRate, basis.interestYears());
            }
        }
    }

    private static PricingPoint point(Basis basis, double underlying, double yield, double years, Double volatility, boolean touched, int afterDays) {
        return new PricingPoint(underlying, yield, volatility == null ? 0 : volatility, basis.rate(), years, touched, basis.today().plusDays(afterDays));
    }

    /**
     * A knock-out product: distance to the strike plus today's premium. Without an end the strike
     * moves by the financing costs, with an end the premium fades until that day.
     */
    private static OptionalDouble knockOut(DerivativeTerms terms, Basis basis, double underlying, BigDecimal fxRate, int afterDays) {
        if (PricingModel.knockedOut(terms, BigDecimal.valueOf(underlying))) return OptionalDouble.of(PricingModel.knockOutAmount(terms).doubleValue());
        OptionalDouble inner = PricingModel.value(terms, point(basis, underlying, 0, 0, null, false, afterDays), fxRate, 0);
        if (inner.isEmpty() || afterDays == 0 && basis.premium() == 0) return inner;
        if (basis.daysToValuation() != null) {
            double left = basis.daysToValuation() <= 0 ? 0 : Math.max(0, 1 - afterDays / (double) basis.daysToValuation());
            return OptionalDouble.of(inner.getAsDouble() + basis.premium() * left);
        }
        double perPiece = terms.strike().doubleValue() * terms.ratio().doubleValue() / (PricingModel.converts(terms) ? fxRate.doubleValue() : 1);
        return OptionalDouble.of(Math.max(0, inner.getAsDouble() + basis.premium() - perPiece * financing(terms, basis) * afterDays / 365.0));
    }

    /** The value at several prices of the underlying at once, for kinds whose calculation yields them together. */
    static double[] models(DerivativeTerms terms, Basis basis, double[] underlyings, double volatility, int afterDays) {
        double years = basis.years(afterDays);
        double held = basis.withoutDividends(basis.underlying(), afterDays);
        double yield = years <= 0 || held >= basis.underlying() ? 0 : Math.log(basis.underlying() / held) / years;
        double[] values = ProductPricing.values(terms, point(basis, basis.underlying(), yield, years, volatility, false, afterDays),
                basis.interestYears(), underlyings).orElseGet(() -> new double[underlyings.length]);
        if (PricingModel.converts(terms)) for (int i = 0; i < values.length; i++) values[i] /= basis.fxRate().doubleValue();
        return values;
    }

    private static Optional<BigDecimal> mid(QuoteSnapshot observed) {
        return observed == null ? Optional.empty()
                : observed.bid().known().flatMap(bid -> observed.ask().known().map(ask -> bid.add(ask).divide(BigDecimal.valueOf(2))));
    }

    /** Resolve the inputs; empty when the terms have no model or the underlying price is missing. */
    Optional<Basis> basis(DerivativeTerms terms, MarketInputs inputs, QuoteSnapshot observed, List<Finding> findings) {
        return basis(terms, inputs, mid(observed), true, findings);
    }

    /** @param ahead whether later days are looked at, where also products without time value cost interest */
    Optional<Basis> basis(DerivativeTerms terms, MarketInputs inputs, Optional<BigDecimal> mid, boolean ahead, List<Finding> findings) {
        return open(terms, inputs, mid, ahead, findings).map(open -> fitted(terms, open, findings));
    }

    /** Everything a valuation starts from but what the price itself says. */
    Optional<Basis> open(DerivativeTerms terms, MarketInputs inputs, Optional<BigDecimal> mid, boolean ahead, List<Finding> findings) {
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
        if (PricingModel.converts(terms)) {
            fx = inputs.fxRate().known().filter(value -> value.signum() > 0).orElse(null);
            if (fx == null) {
                findings.add(Finding.blocking(Finding.Codes.FX_MISSING, "Wechselkurs " + terms.underlyingCurrency() + " je "
                        + terms.settlementCurrency() + " fehlt; Beträge in " + terms.settlementCurrency() + " sind nicht berechenbar."));
            }
        }
        LocalDate today = inputs.at().atZone(zone).toLocalDate();
        Long days = terms.valuationDate() == null ? null : ChronoUnit.DAYS.between(today, terms.valuationDate());
        double rate = 0;
        DividendOutlook dividends = null;
        if (PricingModel.needsVolatility(terms.type()) && days != null && days > 0) {
            rate = rate(terms, inputs, today, days, findings);
            dividends = dividends(terms, inputs, today, findings);
        } else if (ahead && terms.type().leveraged()) {
            rate = rate(terms, inputs, today, days == null ? 365 : Math.max(days, 1), findings);
        }
        Double given = inputs.volatility().known().filter(value -> value.signum() > 0).map(BigDecimal::doubleValue).orElse(null);
        return Optional.of(new Basis(spot.get().doubleValue(), given, false, rate, fx, today, days, mid, dividends, 0));
    }

    /** The same with the volatility or the premium the price contains, where one explains it. */
    Basis fitted(DerivativeTerms terms, Basis open, List<Finding> findings) {
        if (PricingModel.converts(terms) && open.fxRate() == null) return open;
        if (terms.type().hasBarrier()) return open.withPremium(premium(terms, open));
        Long days = open.daysToValuation();
        if (!PricingModel.needsVolatility(terms.type()) || days == null || days <= 0 || open.mid().isEmpty() || open.mid().get().signum() <= 0) return open;
        Double given = open.volatility();
        OptionalDouble fitted = fit(terms, open, open.mid().get().doubleValue());
        if (fitted.isPresent() && fitted.getAsDouble() >= MIN_PLAUSIBLE_VOLATILITY && fitted.getAsDouble() <= MAX_PLAUSIBLE_VOLATILITY) {
            if (given != null && Math.abs(given - fitted.getAsDouble()) > 0.05) {
                findings.add(Finding.info(DerivativeCodes.VOLATILITY_DIFFERS, String.format(java.util.Locale.GERMANY,
                        "Gelieferte Volatilität %.1f %% weicht von der aus dem Kurs abgeleiteten %.1f %% ab; gerechnet wird mit der abgeleiteten.",
                        given * 100, fitted.getAsDouble() * 100)));
            }
            return open.with(fitted.getAsDouble(), true);
        }
        findings.add(Finding.warning(DerivativeCodes.CALIBRATION_IMPLAUSIBLE, fitted.isPresent()
                ? String.format(java.util.Locale.GERMANY, "Der beobachtete Kurs verlangt eine unplausible Volatilität von %.0f %%.", fitted.getAsDouble() * 100)
                : "Der beobachtete Kurs lässt sich mit keiner Volatilität nachbilden."));
        return open;
    }

    /**
     * What a knock-out product costs above its intrinsic value. A usual premium is kept; a price
     * below that value or far above it does not fit the terms and counts as none.
     */
    private static double premium(DerivativeTerms terms, Basis basis) {
        if (basis.mid().isEmpty()) return 0;
        OptionalDouble inner = PricingModel.value(terms, point(basis, basis.underlying(), 0, 0, null, false, 0), basis.fxRate(), 0);
        if (inner.isEmpty() || inner.getAsDouble() <= 0) return 0;
        double premium = basis.mid().get().doubleValue() - inner.getAsDouble();
        return premium < 0 || premium > usualPremium(terms, basis) ? 0 : premium;
    }

    /**
     * How much one knock-out product may cost above its intrinsic value: the issuer's risk of a price
     * jump, and with a last day the financing until then, which is paid at the purchase.
     */
    static double usualPremium(DerivativeTerms terms, Basis basis) {
        double jump = 0.05 * basis.underlying();
        double years = basis.daysToValuation() == null ? 0 : Math.max(0, basis.daysToValuation()) / 365.0;
        double financing = terms.strike().doubleValue() * Math.max(0, financing(terms, basis)) * years;
        return (jump + financing) * terms.ratio().doubleValue() / (PricingModel.converts(terms) ? basis.fxRate().doubleValue() : 1);
    }

    /** The annual rate the issuer charges for the part of the underlying it pays. */
    private static double financing(DerivativeTerms terms, Basis basis) {
        return terms.type() == ProductType.TURBO_LONG ? basis.rate() + FINANCING_MARGIN : FINANCING_MARGIN - basis.rate();
    }

    /** Take the delivered rate, else the reference rate for the product's term; without both use zero and say so. */
    private double rate(DerivativeTerms terms, MarketInputs inputs, LocalDate today, long days, List<Finding> findings) {
        if (inputs.interestRate().available()) return inputs.interestRate().value().doubleValue();
        String currency = terms.underlyingCurrency().isBlank() ? terms.settlementCurrency() : terms.underlyingCurrency();
        Sourced<BigDecimal> reference;
        try {
            reference = carry.rates().rate(currency, today, days);
        } catch (RuntimeException e) {
            reference = Sourced.unavailable("", "Zinsquelle nicht lesbar.");
        }
        if (!reference.available()) {
            findings.add(Finding.info(DerivativeCodes.RATE_ASSUMED_ZERO, "Kein Zins bekannt"
                    + (reference.note().isBlank() ? "" : " (" + reference.note() + ")") + "; gerechnet wird mit 0 %."));
            return 0;
        }
        double value = reference.value().doubleValue();
        String text = String.format(java.util.Locale.GERMANY, "Zins %.2f %% (%s, %s, %s).", value * 100, currency, reference.source(), reference.note());
        findings.add(reference.quality() == DataQuality.STALE ? Finding.warning(DerivativeCodes.RATE_STALE, text + " Der Stand ist veraltet.")
                : Finding.info(DerivativeCodes.RATE_REFERENCE, text));
        return value;
    }

    /** Ask for the dividends until the valuation date; unknown is reported, never read as "none". */
    private DividendOutlook dividends(DerivativeTerms terms, MarketInputs inputs, LocalDate today, List<Finding> findings) {
        if (terms.underlying().isEmpty()) {
            findings.add(Finding.info(DerivativeCodes.DIVIDENDS_UNKNOWN, "Basiswert nicht zugeordnet: Dividenden bleiben unberücksichtigt."));
            return null;
        }
        DividendOutlook outlook;
        try {
            outlook = carry.dividends().outlook(terms.underlying().get(), terms.underlyingCurrency(), today, terms.valuationDate(), inputs.at());
        } catch (RuntimeException e) {
            outlook = DividendOutlook.unknown("Dividendenquelle nicht lesbar.");
        }
        if (outlook == null || !outlook.known()) {
            findings.add(Finding.info(DerivativeCodes.DIVIDENDS_UNKNOWN, "Dividenden bis zum Bewertungstag unbekannt"
                    + (outlook == null || outlook.note().isBlank() ? "" : " (" + outlook.note() + ")") + "; gerechnet wird ohne."));
            return null;
        }
        if (outlook.payments().isEmpty() && outlook.yield() == null) return outlook;
        StringBuilder text = new StringBuilder("Dividenden bis zum Bewertungstag berücksichtigt: ");
        if (outlook.yield() != null) {
            text.append(String.format(java.util.Locale.GERMANY, "laufende Rendite %.2f %%", outlook.yield().doubleValue() * 100));
        } else {
            text.append(outlook.payments().stream().map(payment -> payment.amount().toPlainString() + " am " + payment.exDay())
                    .collect(java.util.stream.Collectors.joining(", ")));
        }
        text.append(" (").append(outlook.source()).append("). ").append(outlook.note());
        findings.add(outlook.estimated() ? Finding.warning(DerivativeCodes.DIVIDENDS_ESTIMATED, text.toString())
                : Finding.info(DerivativeCodes.DIVIDENDS_APPLIED, text.toString()));
        return outlook;
    }

    /**
     * Find the volatility that reproduces a price. A capped product is not monotone in the
     * volatility, so several may do: take the one nearest to the volatility known for the
     * underlying, without one the lowest.
     */
    private static OptionalDouble fit(DerivativeTerms terms, Basis basis, double price) {
        double step = terms.type() == ProductType.EXPRESS_CERTIFICATE ? SCAN_STEP_EXPRESS : SCAN_STEP;
        DoubleUnaryOperator gap = volatility -> model(terms, basis, basis.underlying(), volatility, basis.fxRate(), 0).orElse(Double.NaN) - price;
        double start = basis.volatility() == null ? SCAN_FROM : Math.min(SCAN_TO, Math.max(SCAN_FROM, basis.volatility()));
        double startGap = gap.applyAsDouble(start);
        if (Double.isNaN(startGap)) return OptionalDouble.empty();
        double above = start;
        double aboveGap = startGap;
        double below = start;
        double belowGap = startGap;
        while (above < SCAN_TO || below > SCAN_FROM) {
            if (above < SCAN_TO) {
                double next = Math.min(SCAN_TO, above + step);
                double nextGap = gap.applyAsDouble(next);
                if (aboveGap * nextGap <= 0) return OptionalDouble.of(crossing(gap, above, aboveGap, next));
                above = next;
                aboveGap = nextGap;
            }
            if (below > SCAN_FROM) {
                double next = Math.max(SCAN_FROM, below - step);
                double nextGap = gap.applyAsDouble(next);
                if (belowGap * nextGap <= 0) return OptionalDouble.of(crossing(gap, below, belowGap, next));
                below = next;
                belowGap = nextGap;
            }
        }
        return OptionalDouble.empty();
    }

    /** Where a gap closes between {@code from}, where it is {@code fromGap}, and {@code to}. */
    private static double crossing(DoubleUnaryOperator gap, double from, double fromGap, double to) {
        if (fromGap == 0) return from;
        double open = from;
        double closed = to;
        for (int i = 0; i < 40 && Math.abs(closed - open) > 1e-7; i++) {
            double middle = (open + closed) / 2;
            if (fromGap * gap.applyAsDouble(middle) <= 0) closed = middle; else open = middle;
        }
        return (open + closed) / 2;
    }

    Valuation value(DerivativeTerms terms, MarketInputs inputs, QuoteSnapshot observed) {
        List<Finding> findings = new ArrayList<>();
        Optional<Basis> resolved = basis(terms, inputs, mid(observed), false, findings);
        String modelId = PricingModel.modelId(terms.type());
        if (resolved.isEmpty()) {
            Calibration calibration = Finding.contains(findings, Finding.Codes.DATA_MISSING) ? Calibration.INPUTS_MISSING : Calibration.NO_MODEL;
            return new Valuation(modelId, PricingModel.VERSION, calibration, null, null, null, null, null, null, null, null, null, findings);
        }
        // The premium of a knock-out product is what the model leaves open; show it as a deviation instead of hiding it.
        Basis basis = resolved.get().withPremium(0);
        if (PricingModel.converts(terms) && basis.fxRate() == null) {
            return new Valuation(modelId, PricingModel.VERSION, Calibration.INPUTS_MISSING, null, null, null, null, null, null, null, null, null, findings);
        }
        Optional<BigDecimal> intrinsic = PricingModel.payout(terms, inputs.underlyingPrice().value(), basis.fxRate());
        Optional<BigDecimal> maxPayout = PricingModel.maxPayout(terms, basis.fxRate());
        Optional<BigDecimal> ask = observed == null ? Optional.empty() : observed.ask().known();
        Optional<BigDecimal> breakEven = ask.flatMap(price -> PricingModel.breakEven(terms, price, basis.fxRate(), basis.interestYears()))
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

        OptionalDouble model = model(terms, basis, basis.underlying(), basis.volatility(), basis.fxRate(), 0);
        if (model.isEmpty()) {
            return new Valuation(modelId, PricingModel.VERSION, Calibration.INPUTS_MISSING, null, intrinsic, null, null, null, null,
                    breakEven, maxPayout, null, findings);
        }
        double value = model.getAsDouble();
        double bump = basis.underlying() * 0.001;
        double up = model(terms, basis, basis.underlying() + bump, basis.volatility(), basis.fxRate(), 0).orElse(value);
        double down = model(terms, basis, basis.underlying() - bump, basis.volatility(), basis.fxRate(), 0).orElse(value);
        double delta = (up - down) / (2 * bump);
        Valuation.Greeks greeks = greeks(terms, basis, value, delta);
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
                breakEven, maxPayout, deviation, findings, Optional.of(greeks));
    }

    /** How the value reacts to the underlying, to a passing day and to the volatility, by recalculating with small changes. */
    private static Valuation.Greeks greeks(DerivativeTerms terms, Basis basis, double value, double delta) {
        double step = basis.underlying() * 0.01;
        double above = model(terms, basis, basis.underlying() + step, basis.volatility(), basis.fxRate(), 0).orElse(value);
        double below = model(terms, basis, basis.underlying() - step, basis.volatility(), basis.fxRate(), 0).orElse(value);
        double tomorrow = model(terms, basis, basis.underlying(), basis.volatility(), basis.fxRate(), 1).orElse(value);
        double wilder = basis.volatility() == null ? value
                : model(terms, basis, basis.underlying(), basis.volatility() + 0.01, basis.fxRate(), 0).orElse(value);
        return new Valuation.Greeks(round(delta, 6), round((above - 2 * value + below) / (step * step), 8), round(tomorrow - value, 6), round(wilder - value, 6));
    }

    static BigDecimal round(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP);
    }
}
