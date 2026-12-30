package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * The value of one product at any price on any day, fitted to its quote. The volatility is taken
 * from the price where one explains it; what then still differs is kept as a premium that fades
 * until the last day. A price the terms cannot explain gives no curve: then terms or price are wrong.
 */
final class FittedCurve implements ProductCurve {
    /** Without any volatility known, a common share is taken to fluctuate this much. */
    static final double ASSUMED_VOLATILITY = 0.30;
    /** A price further from the model than this part of itself does not belong to the terms. */
    private static final double UNEXPLAINED = 0.25;
    private static final int TABLE_POINTS = 160;
    private static final int TABLES = 24;

    private final DerivativeTerms terms;
    private final Valuer.Basis basis;
    private final double mid;
    private final double spread;
    private final double volatility;
    private final double premium;
    /** Values of an express certificate per day and volatility; one table costs as much as a single value. */
    private final Map<Long, double[]> tables = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, double[]> eldest) {
            return size() > TABLES;
        }
    };
    private final double[] levels;

    private FittedCurve(DerivativeTerms terms, Valuer.Basis basis, double mid, double spread, double volatility, double premium) {
        this.terms = terms;
        this.basis = basis;
        this.mid = mid;
        this.spread = spread;
        this.volatility = volatility;
        this.premium = premium;
        if (terms.type() == ProductType.EXPRESS_CERTIFICATE) {
            levels = new double[TABLE_POINTS];
            for (int i = 0; i < TABLE_POINTS; i++) levels[i] = basis.underlying() * 0.15 * Math.pow(20, i / (double) (TABLE_POINTS - 1));
        } else {
            levels = null;
        }
    }

    /**
     * @param bid price a sale brings; {@code null} when only the ask is known
     * @param ask price a purchase costs; {@code null} when only the bid is known
     */
    static Optional<FittedCurve> of(Valuer valuer, DerivativeTerms terms, BigDecimal bid, BigDecimal ask, MarketInputs inputs, List<Finding> findings) {
        BigDecimal known = ask != null && ask.signum() > 0 ? ask : bid;
        if (known == null || known.signum() <= 0) {
            findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Kurs des Produkts fehlt."));
            return Optional.empty();
        }
        boolean both = bid != null && bid.signum() > 0 && ask != null && ask.compareTo(bid) >= 0;
        double mid = both ? (bid.doubleValue() + ask.doubleValue()) / 2 : known.doubleValue();
        double spread = both ? ask.doubleValue() - bid.doubleValue() : 0;
        if (!both) findings.add(Finding.warning(DerivativeCodes.SPREAD_UNKNOWN, "Nur ein Kurs bekannt: Die Kosten der Spanne fehlen."));
        Optional<Valuer.Basis> open = valuer.open(terms, inputs, Optional.of(BigDecimal.valueOf(mid)), true, findings);
        if (open.isEmpty() || PricingModel.converts(terms) && open.get().fxRate() == null) return Optional.empty();
        if (terms.type() != ProductType.EXPRESS_CERTIFICATE) return fit(valuer, terms, open.get(), mid, spread, findings);
        return valuer.kept(new Quoted(terms, open.get(), mid, spread), more -> fit(valuer, terms, open.get(), mid, spread, more), findings);
    }

    /** What a curve follows from. */
    record Quoted(DerivativeTerms terms, Valuer.Basis basis, double mid, double spread) {
    }

    private static Optional<FittedCurve> fit(Valuer valuer, DerivativeTerms terms, Valuer.Basis open, double mid, double spread, List<Finding> findings) {
        Valuer.Basis basis = valuer.fitted(terms, open, findings);
        double volatility = 0;
        boolean fluctuates = PricingModel.needsVolatility(terms.type()) || terms.type() == ProductType.FACTOR_LONG || terms.type() == ProductType.FACTOR_SHORT;
        if (fluctuates) {
            if (basis.volatility() != null) {
                volatility = basis.volatility();
                if (!basis.fitted()) {
                    findings.add(Finding.info(DerivativeCodes.VOLATILITY_BORROWED, String.format(java.util.Locale.GERMANY,
                            "Gerechnet mit der Schwankung des Basiswerts von %.0f %%.", volatility * 100)));
                }
            } else {
                volatility = ASSUMED_VOLATILITY;
                findings.add(Finding.warning(DerivativeCodes.VOLATILITY_ASSUMED, String.format(java.util.Locale.GERMANY,
                        "Die Schwankung des Basiswerts ist unbekannt; gerechnet wird mit %.0f %%.", volatility * 100)));
            }
        }
        OptionalDouble today = Valuer.model(terms, basis.withPremium(0), basis.underlying(), volatility, basis.fxRate(), 0,
                beyondWatchedBarrier(terms, basis.underlying()));
        if (today.isEmpty()) {
            findings.add(Finding.blocking(DerivativeCodes.TERMS_INCOMPLETE, "Die Bedingungen reichen nicht für eine Rechnung."));
            return Optional.empty();
        }
        double premium = mid - today.getAsDouble();
        // A knock-out product close to its strike costs a multiple of its intrinsic value; what counts there is the size of the premium itself.
        double most = terms.type().hasBarrier() ? Math.max(UNEXPLAINED * mid, Valuer.usualPremium(terms, basis)) : UNEXPLAINED * mid;
        if (premium < -UNEXPLAINED * mid || premium > most) {
            findings.add(Finding.blocking(DerivativeCodes.PRICE_UNEXPLAINED, String.format(java.util.Locale.GERMANY,
                    "Kurs %.4f und Bedingungen (rechnerisch %.4f) passen nicht zusammen.", mid, today.getAsDouble())));
            return Optional.empty();
        }
        // A knock-out product carries its premium in the basis, where it fades or stays as the product does.
        boolean knockOut = terms.type().hasBarrier();
        return Optional.of(new FittedCurve(terms, basis.withPremium(knockOut ? premium : 0), mid, spread, volatility, knockOut ? 0 : premium));
    }

    /** Whether a price touches a barrier that ends a bonus or a protection while the product lives on. */
    static boolean beyondWatchedBarrier(DerivativeTerms terms, double underlying) {
        if (terms.barrier() == null) return false;
        double barrier = terms.barrier().doubleValue();
        return switch (terms.type()) {
            case BONUS_CERTIFICATE -> underlying <= barrier;
            case REVERSE_BONUS_CERTIFICATE -> underlying >= barrier;
            case REVERSE_CONVERTIBLE -> !terms.certificate().barrierAtEnd() && underlying <= barrier;
            default -> false;
        };
    }

    @Override public DerivativeTerms terms() {
        return terms;
    }

    @Override public double start() {
        return basis.underlying();
    }

    @Override public double price() {
        return mid;
    }

    @Override public double spread() {
        return spread;
    }

    @Override public OptionalInt days() {
        return basis.daysToValuation() == null ? OptionalInt.empty() : OptionalInt.of((int) Math.max(0, basis.daysToValuation()));
    }

    @Override public OptionalDouble volatility() {
        return volatility > 0 ? OptionalDouble.of(volatility) : OptionalDouble.empty();
    }

    @Override public boolean volatilityFitted() {
        return basis.fitted();
    }

    @Override public double worth(double underlying, int day, double volatilityShift, boolean touched) {
        double price = Math.max(underlying, 1e-9);
        if (terms.type().hasBarrier() && (touched || beyondBarrier(price))) return PricingModel.knockOutAmount(terms).doubleValue();
        boolean lost = touched || beyondWatchedBarrier(terms, price);
        if (settled(day)) {
            return PricingModel.payout(terms, BigDecimal.valueOf(price), basis.fxRate(), lost, basis.interestYears()).map(BigDecimal::doubleValue).orElse(Double.NaN);
        }
        double moved = volatility <= 0 ? 0 : Math.max(0.01, volatility + volatilityShift);
        double model = terms.type() == ProductType.EXPRESS_CERTIFICATE ? fromTable(price, day, moved)
                : Valuer.model(terms, basis, price, moved, basis.fxRate(), day, lost).orElse(Double.NaN);
        double left = basis.daysToValuation() == null || basis.daysToValuation() <= 0 ? 1 : 1 - day / (double) basis.daysToValuation();
        return Math.max(0, model + premium * left);
    }

    private double fromTable(double price, int day, double moved) {
        double[] values;
        synchronized (tables) {
            values = tables.computeIfAbsent(day * 1_000_000L + Math.round(moved * 100_000), key -> Valuer.models(terms, basis, levels, moved, day));
        }
        double position = Math.log(price / levels[0]) / Math.log(levels[levels.length - 1] / levels[0]) * (levels.length - 1);
        if (position <= 0) return values[0] * price / levels[0];
        if (position >= levels.length - 1) return values[levels.length - 1];
        int index = (int) position;
        double share = (price - levels[index]) / (levels[index + 1] - levels[index]);
        return values[index] + share * (values[index + 1] - values[index]);
    }
}
