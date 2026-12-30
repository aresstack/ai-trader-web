package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.Scenario;
import com.aresstack.aitrader.domain.trading.derivative.ScenarioResult;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Walk a product along a conditional path of its underlying, day by day. The value per piece does
 * not depend on the position size, so calculate it once ({@link PiecePath}) and apply quantity and
 * fees afterwards ({@link #settle}). Value sales at a modelled bid: model value minus half the
 * observed spread. Nothing here is a forecast.
 */
final class ScenarioEngine {
    static final BigDecimal DIP_PERCENT = new BigDecimal("-3");
    static final int DIP_DELAY_DAYS = 14;
    static final BigDecimal VOLATILITY_SHOCK = new BigDecimal("-0.05");
    static final BigDecimal FX_SHOCK_PERCENT = new BigDecimal("5");

    private final Valuer valuer;
    private final CostPlanning costs;

    ScenarioEngine(Valuer valuer, CostPlanning costs) {
        this.valuer = valuer;
        this.costs = costs;
    }

    /**
     * The value of one piece on every day of a scenario.
     *
     * @param bid           modelled bid per piece per day; {@code null} where it cannot be calculated
     * @param settledFrom   first day the product is paid out instead of sold, at the valuation date or a barrier; -1 when it stays tradable
     * @param stayAtLowBid  bid on the last day if the underlying stayed at its low; {@code null} when unknown
     */
    record PiecePath(Scenario scenario, double[] underlying, Double[] bid, int lowDay, int settledFrom, boolean terminated,
                     Double stayAtLowBid, boolean stayAtLowSettled, List<Finding> findings) {
        int lastDay() {
            return underlying.length - 1;
        }
    }

    /** Build the standard scenarios of a profile; empty when price target or underlying price are missing. */
    static List<Scenario> standard(ValuationProfile profile, MarketInputs inputs) {
        Optional<BigDecimal> spot = inputs.underlyingPrice().known().filter(value -> value.signum() > 0);
        if (spot.isEmpty() || profile.targetUnderlying() == null || profile.targetDays() <= 0) return List.of();
        BigDecimal target = profile.targetUnderlying().divide(spot.get(), 10, RoundingMode.HALF_UP).subtract(BigDecimal.ONE)
                .multiply(BigDecimal.valueOf(100)).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        int days = profile.targetDays();
        List<Scenario.Point> base = List.of(new Scenario.Point(0, BigDecimal.ZERO), new Scenario.Point(days, target));
        List<Scenario.Point> dip = List.of(new Scenario.Point(0, BigDecimal.ZERO), new Scenario.Point(DIP_DELAY_DAYS, DIP_PERCENT),
                new Scenario.Point(days + DIP_DELAY_DAYS, target));
        List<Scenario> scenarios = new ArrayList<>();
        scenarios.add(new Scenario("base-" + days + "d", "Ziel nach " + days + " Tagen", base, null, null));
        scenarios.add(new Scenario("dip-3pct-14d-delay", "3 % Rückgang, Ziel 14 Tage später", dip, null, null));
        scenarios.add(new Scenario("dip-vol-minus5", "Rückgang, Volatilität −5 Punkte", dip, VOLATILITY_SHOCK, null));
        if (inputs.fxRate().available()) {
            scenarios.add(new Scenario("dip-fx-plus5", "Rückgang, Wechselkurs +5 %", dip, null, FX_SHOCK_PERCENT));
            scenarios.add(new Scenario("dip-vol-fx", "Rückgang, Volatilität −5 Punkte und Wechselkurs +5 %", dip, VOLATILITY_SHOCK, FX_SHOCK_PERCENT));
        }
        return scenarios;
    }

    /** Calculate the per-piece path; empty when the product has no model or the underlying price is missing. */
    Optional<PiecePath> piecePath(ProductCandidate candidate, MarketInputs inputs, Scenario scenario, List<Finding> findings) {
        DerivativeTerms terms = candidate.terms();
        Optional<Valuer.Basis> resolved = valuer.basis(terms, inputs, candidate.quote(), findings);
        if (resolved.isEmpty()) return Optional.empty();
        Valuer.Basis basis = resolved.get();
        if (PricingModel.converts(terms) && basis.fxRate() == null) return Optional.empty();

        BigDecimal fx = basis.fxRate();
        if (scenario.fxShiftPercent() != null) {
            if (fx == null) {
                findings.add(Finding.info(DerivativeCodes.FX_NOT_NEEDED, "Das Produkt hängt nicht vom Wechselkurs ab; der Währungsschock ändert nichts."));
            } else {
                fx = fx.multiply(BigDecimal.ONE.add(scenario.fxShiftPercent().movePointLeft(2)));
            }
        }
        Double volatility = basis.volatility();
        if (volatility != null && scenario.volatilityShift() != null) {
            volatility = Math.max(0.01, volatility + scenario.volatilityShift().doubleValue());
        }
        boolean needsVol = PricingModel.needsVolatility(terms.type());
        if (needsVol && volatility == null) {
            findings.add(Finding.warning(Finding.Codes.VOLATILITY_MISSING,
                    "Keine verwendbare Volatilität: Werte vor dem Bewertungstag sind nicht berechenbar."));
        }
        Optional<BigDecimal> spread = candidate.quote().spread().filter(value -> value.signum() >= 0);
        if (spread.isEmpty()) {
            findings.add(Finding.warning(DerivativeCodes.SPREAD_UNKNOWN, "Spanne unbekannt: Verkaufswerte entsprechen dem Modellwert ohne Abschlag."));
        }
        double halfSpread = spread.map(BigDecimal::doubleValue).orElse(0.0) / 2;

        int lastDay = scenario.lastDay();
        double[] underlying = new double[lastDay + 1];
        for (int day = 0; day <= lastDay; day++) underlying[day] = basis.underlying() * (1 + changeAt(scenario, day) / 100);
        int lowDay = 0;
        for (int day = 1; day <= lastDay; day++) if (underlying[day] < underlying[lowDay] - 1e-12) lowDay = day;
        if (!terms.type().gainsWhenUnderlyingRises()) {
            lowDay = 0;
            for (int day = 1; day <= lastDay; day++) if (underlying[day] > underlying[lowDay] + 1e-12) lowDay = day;
        }

        Double[] bid = new Double[lastDay + 1];
        int settledFrom = -1;
        Double settledValue = null;
        boolean terminated = false;
        boolean touched = false;
        for (int day = 0; day <= lastDay; day++) {
            if (settledFrom >= 0) {
                bid[day] = settledValue;
                continue;
            }
            if (PricingModel.knockedOut(terms, BigDecimal.valueOf(underlying[day]))) {
                terminated = true;
                settledFrom = day;
                settledValue = PricingModel.knockOutAmount(terms).doubleValue();
                bid[day] = settledValue;
                findings.add(Finding.warning(DerivativeCodes.KNOCKED_OUT, "Tag " + day + ": Basiswert erreicht die Barriere "
                        + terms.barrier().toPlainString() + ". Das Produkt endet; eine spätere Erholung zählt nicht mehr."));
                continue;
            }
            if (!touched && FittedCurve.beyondWatchedBarrier(terms, underlying[day])) {
                touched = true;
                findings.add(Finding.warning(DerivativeCodes.BARRIER_TOUCHED, "Tag " + day + ": Basiswert erreicht die Barriere "
                        + terms.barrier().toPlainString() + ". Der Schutz entfällt; das Produkt läuft weiter."));
            }
            if (basis.daysToValuation() != null && day >= basis.daysToValuation()) {
                settledFrom = day;
                BigDecimal payout = PricingModel.payout(terms, BigDecimal.valueOf(underlying[day]), fx, touched, basis.interestYears()).orElse(null);
                settledValue = payout == null ? null : payout.doubleValue();
                bid[day] = settledValue;
                findings.add(Finding.info(DerivativeCodes.SETTLED_ON_PATH, "Tag " + day + ": Bewertungstag erreicht; ab hier gilt die Auszahlung."));
                continue;
            }
            OptionalDouble value = Valuer.model(terms, basis, underlying[day], volatility, fx, day, touched);
            bid[day] = value.isPresent() ? Math.max(0, value.getAsDouble() - halfSpread) : null;
        }

        // Price the case without recovery: the underlying stays at its low until the last day.
        Double stayAtLow;
        boolean stayAtLowSettled = false;
        if (terminated) {
            stayAtLow = settledValue;
            stayAtLowSettled = true;
        } else if (basis.daysToValuation() != null && lastDay >= basis.daysToValuation()) {
            stayAtLow = PricingModel.payout(terms, BigDecimal.valueOf(underlying[lowDay]), fx, touched, basis.interestYears()).map(BigDecimal::doubleValue).orElse(null);
            stayAtLowSettled = true;
        } else {
            OptionalDouble value = Valuer.model(terms, basis, underlying[lowDay], volatility, fx, lastDay, touched);
            stayAtLow = value.isPresent() ? Math.max(0, value.getAsDouble() - halfSpread) : null;
        }
        return Optional.of(new PiecePath(scenario, underlying, bid, lowDay, settledFrom, terminated, stayAtLow, stayAtLowSettled, findings));
    }

    /** Interpolate the path linearly between its way points; before the first one the underlying is unchanged. */
    static double changeAt(Scenario scenario, int day) {
        List<Scenario.Point> path = scenario.path();
        Scenario.Point previous = new Scenario.Point(0, BigDecimal.ZERO);
        for (Scenario.Point point : path) {
            if (point.day() == day) return point.changePercent().doubleValue();
            if (point.day() > day) {
                double span = point.day() - previous.day();
                double share = span == 0 ? 1 : (day - previous.day()) / span;
                return previous.changePercent().doubleValue() + share * (point.changePercent().doubleValue() - previous.changePercent().doubleValue());
            }
            previous = point;
        }
        return previous.changePercent().doubleValue();
    }

    /** Apply quantity and fees to a per-piece path. The purchase is priced at the observed ask. */
    ScenarioResult settle(ProductCandidate candidate, MarketInputs inputs, PiecePath path, BigDecimal quantity) {
        List<Finding> findings = new ArrayList<>(path.findings());
        Scenario scenario = path.scenario();
        Optional<BigDecimal> ask = candidate.quote().ask().known().filter(value -> value.signum() > 0);
        String currency = currency(candidate);
        if (ask.isEmpty() || quantity == null || quantity.signum() <= 0) {
            findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, ask.isEmpty() ? "Briefkurs fehlt." : "Stückzahl fehlt."));
            return new ScenarioResult(scenario, quantity, null, null, null, null, null, null, path.terminated(), findings);
        }
        boolean[] grossOnly = {false};
        BigDecimal purchaseVolume = quantity.multiply(ask.get());
        BigDecimal cost = purchaseVolume.add(fee(candidate, inputs, OrderDraft.Side.BUY, quantity, purchaseVolume, currency, grossOnly));

        List<ScenarioResult.Value> values = new ArrayList<>();
        BigDecimal[] net = new BigDecimal[path.lastDay() + 1];
        BigDecimal worst = null;
        for (int day = 0; day <= path.lastDay(); day++) {
            Double bid = path.bid()[day];
            BigDecimal price = BigDecimal.valueOf(path.underlying()[day]).setScale(4, RoundingMode.HALF_UP);
            if (bid == null) {
                values.add(new ScenarioResult.Value(day, price, Optional.empty()));
                continue;
            }
            BigDecimal gross = cents(quantity.multiply(BigDecimal.valueOf(bid)));
            boolean paidOut = path.settledFrom() >= 0 && day >= path.settledFrom();
            net[day] = paidOut ? gross : gross.subtract(fee(candidate, inputs, OrderDraft.Side.SELL, quantity, gross, currency, grossOnly));
            values.add(new ScenarioResult.Value(day, price, Optional.of(new Money(gross, currency))));
            if (worst == null || net[day].compareTo(worst) < 0) worst = net[day];
        }
        Optional<Money> valueAtLow = values.get(path.lowDay()).positionValue();
        Optional<Money> interimLoss = worst == null ? Optional.empty()
                : Optional.of(new Money(cents(cost.subtract(worst).max(BigDecimal.ZERO)), currency));
        Optional<Integer> recovery = Optional.empty();
        for (int day = path.lowDay(); day <= path.lastDay(); day++) {
            if (net[day] != null && net[day].compareTo(cost) >= 0) {
                recovery = Optional.of(day);
                break;
            }
        }
        Optional<Money> lossWithoutRecovery = Optional.empty();
        if (path.stayAtLowBid() != null) {
            BigDecimal gross = cents(quantity.multiply(BigDecimal.valueOf(path.stayAtLowBid())));
            BigDecimal proceeds = path.stayAtLowSettled() ? gross
                    : gross.subtract(fee(candidate, inputs, OrderDraft.Side.SELL, quantity, gross, currency, grossOnly));
            lossWithoutRecovery = Optional.of(new Money(cents(cost.subtract(proceeds)), currency));
        }
        Optional<Money> resultAtTarget = net[path.lastDay()] == null ? Optional.empty()
                : Optional.of(new Money(cents(net[path.lastDay()].subtract(cost)), currency));
        if (grossOnly[0]) {
            findings.add(Finding.warning(DerivativeCodes.GROSS_ONLY,
                    "Gebühren unbekannt: Die Ergebnisse sind Bruttowerte ohne Orderkosten, nicht kostenfrei."));
        }
        findings.add(Finding.info(DerivativeCodes.CONDITIONAL, "Bedingte Rechnung für diesen Pfad; keine Prognose und keine Trefferwahrscheinlichkeit."));
        return new ScenarioResult(scenario, quantity, values, valueAtLow, interimLoss, recovery, lossWithoutRecovery, resultAtTarget,
                path.terminated(), distinct(findings));
    }

    /** Ask the cost planning for a fee; an unknown fee counts as zero and marks the result as gross. */
    private BigDecimal fee(ProductCandidate candidate, MarketInputs inputs, OrderDraft.Side side, BigDecimal quantity, BigDecimal volume,
                           String currency, boolean[] grossOnly) {
        Optional<Money> total = feeQuote(candidate, inputs, side, quantity, volume, currency).total();
        if (total.isEmpty() || !total.get().currency().equals(currency)) {
            grossOnly[0] = true;
            return BigDecimal.ZERO;
        }
        return total.get().amount();
    }

    FeeQuote feeQuote(ProductCandidate candidate, MarketInputs inputs, OrderDraft.Side side, BigDecimal quantity, BigDecimal volume, String currency) {
        return feeQuote(candidate.terms(), DirectTrading.names(candidate.quote().listing(), candidate.terms().issuer()), inputs, side, quantity, volume, currency);
    }

    /** @param exchangeId trading venue; empty when it is not chosen yet, as for a finder row */
    FeeQuote feeQuote(DerivativeTerms terms, String exchangeId, MarketInputs inputs, OrderDraft.Side side, BigDecimal quantity, BigDecimal volume, String currency) {
        try {
            Set<String> brokers = costs.tariff().rules().stream().map(FeeRule::broker).filter(broker -> !broker.isEmpty()).collect(Collectors.toSet());
            String broker = brokers.size() == 1 ? brokers.iterator().next() : "";
            FeeRequest request = new FeeRequest(broker, "", exchangeId, terms.issuer(), terms.type().tariffGroup(), side, OrderDraft.Type.LIMIT,
                    quantity, new Money(volume, currency), inputs.at(), 1);
            return costs.fee(request);
        } catch (RuntimeException e) {
            return FeeQuote.unknown("", "Kostenplanung nicht verfügbar.");
        }
    }

    /**
     * Where an order for a product is taken to go when no venue is chosen yet, as for a finder row:
     * nowhere in particular when the tariff charges the same everywhere, otherwise the venue it names
     * with the lowest fee for a purchase and its sale. Empty when the tariff answers neither way.
     */
    String usualVenue(DerivativeTerms terms, MarketInputs inputs, BigDecimal quantity, BigDecimal volume, String currency) {
        if (roundTrip(terms, "", inputs, quantity, volume, currency).isPresent()) return "";
        List<String> venues;
        try {
            venues = costs.tariff().rules().stream().map(FeeRule::venue).filter(venue -> !venue.isBlank()).distinct().toList();
        } catch (RuntimeException e) {
            return "";
        }
        String best = "";
        BigDecimal lowest = null;
        for (String venue : venues) {
            Optional<BigDecimal> fees = roundTrip(terms, venue, inputs, quantity, volume, currency);
            if (fees.isPresent() && (lowest == null || fees.get().compareTo(lowest) < 0)) {
                lowest = fees.get();
                best = venue;
            }
        }
        return best;
    }

    private Optional<BigDecimal> roundTrip(DerivativeTerms terms, String venue, MarketInputs inputs, BigDecimal quantity, BigDecimal volume, String currency) {
        Optional<Money> buy = feeQuote(terms, venue, inputs, OrderDraft.Side.BUY, quantity, volume, currency).total();
        Optional<Money> sell = feeQuote(terms, venue, inputs, OrderDraft.Side.SELL, quantity, volume, currency).total();
        return buy.isEmpty() || sell.isEmpty() ? Optional.empty() : Optional.of(buy.get().amount().add(sell.get().amount()));
    }

    static String currency(ProductCandidate candidate) {
        String listing = candidate.quote().listing().currency();
        if (listing != null && !listing.isBlank()) return listing.toUpperCase(java.util.Locale.ROOT);
        String settlement = candidate.terms().settlementCurrency();
        return settlement.isBlank() ? "EUR" : settlement.toUpperCase(java.util.Locale.ROOT);
    }

    static BigDecimal cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    static List<Finding> distinct(List<Finding> findings) {
        return findings.stream().distinct().toList();
    }
}
