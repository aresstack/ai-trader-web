package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAssessment;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.ProductComparison;
import com.aresstack.aitrader.domain.trading.derivative.Scenario;
import com.aresstack.aitrader.domain.trading.derivative.ScenarioResult;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Measure frozen candidates against a profile and sort them into remaining-term groups. Size every
 * product to the smallest quantity that reaches the profile's net profit, so products are compared
 * for the same goal; prefer the one that loses least in its worst scenario. Reject with reasons and
 * accept "no match".
 */
final class ProductComparer {
    /** Largest difference of relative strike or relative cap width, in percentage points, for an isolated term effect. */
    static final BigDecimal SIMILARITY_POINTS = new BigDecimal("2.5");
    private static final int MAX_SEARCH_STEPS = 200;

    private final Valuer valuer;
    private final ScenarioEngine engine;
    private final ZoneId zone;

    ProductComparer(Valuer valuer, ScenarioEngine engine, ZoneId zone) {
        this.valuer = valuer;
        this.engine = engine;
        this.zone = zone;
    }

    ProductComparison compare(ValuationProfile profile, List<ProductCandidate> candidates, MarketInputs inputs) {
        List<Finding> findings = new ArrayList<>();
        List<Scenario> scenarios = ScenarioEngine.standard(profile, inputs);
        if (scenarios.isEmpty()) {
            findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Kursziel oder Kurs des Basiswerts fehlt; ohne beides gibt es keine Szenarien."));
        }
        LocalDate today = inputs.at().atZone(zone).toLocalDate();
        Optional<ProductCandidate> reference = reference(profile, candidates, today);
        List<ProductAssessment> assessments = new ArrayList<>();
        for (ProductCandidate candidate : candidates) {
            assessments.add(assess(profile, candidate, inputs, scenarios, today, reference.orElse(null)));
        }
        assessments.sort(Comparator.comparingInt(ProductAssessment::maturityBucket).thenComparingLong(ProductAssessment::daysFromTarget)
                .thenComparing(assessment -> assessment.candidate().terms().product().key()));

        Optional<ProductAssessment> preferred = assessments.stream().filter(ProductAssessment::qualifies)
                .filter(assessment -> assessment.worstScenarioLoss().isPresent())
                .min(Comparator.comparing((ProductAssessment assessment) -> assessment.worstScenarioLoss().get().amount())
                        .thenComparing(assessment -> assessment.spread().orElse(BigDecimal.ZERO))
                        .thenComparing(assessment -> assessment.candidate().terms().product().key()));
        if (candidates.isEmpty()) {
            findings.add(Finding.info(DerivativeCodes.NO_MATCH, "Keine Kandidaten übergeben."));
        } else if (preferred.isEmpty()) {
            findings.add(Finding.info(DerivativeCodes.NO_MATCH, "Kein Treffer: Kein Kandidat erfüllt das Profil. Die Gründe stehen je Produkt."));
        }
        findings.add(Finding.info(DerivativeCodes.CONDITIONAL,
                "Alle Zahlen sind bedingte Modellrechnungen, keine Brokerkurse, keine Prognose und keine Trefferwahrscheinlichkeit."));
        return new ProductComparison(profile, inputs, inputs.at(), assessments, preferred, findings, PricingModel.VERSION);
    }

    /** Pick the product the others are compared with: allowed, valuable and closest to the target term plus buffer. */
    private Optional<ProductCandidate> reference(ValuationProfile profile, List<ProductCandidate> candidates, LocalDate today) {
        long wanted = (long) profile.targetDays() + profile.timeBufferDays();
        return candidates.stream()
                .filter(candidate -> profile.allowed().contains(candidate.terms().type()))
                .filter(candidate -> !Finding.anyBlocks(PricingModel.gaps(candidate.terms())))
                .filter(candidate -> candidate.terms().daysToValuation(today).filter(days -> days >= wanted).isPresent())
                .min(Comparator.comparingLong((ProductCandidate candidate) -> candidate.terms().daysToValuation(today).orElseThrow())
                        .thenComparing(candidate -> candidate.terms().product().key()));
    }

    private ProductAssessment assess(ValuationProfile profile, ProductCandidate candidate, MarketInputs inputs, List<Scenario> scenarios,
                                     LocalDate today, ProductCandidate reference) {
        DerivativeTerms terms = candidate.terms();
        List<Finding> rejections = new ArrayList<>();
        List<Finding> hints = new ArrayList<>();
        Valuation valuation = valuer.value(terms, inputs, candidate.quote());
        Optional<Long> days = terms.daysToValuation(today);
        int bucket = days.map(ValuationProfile::bucketFor).orElse(0);
        long daysFromTarget = days.map(value -> value - profile.targetDays()).orElse(0L);
        Optional<BigDecimal> spot = inputs.underlyingPrice().known().filter(value -> value.signum() > 0);
        Optional<BigDecimal> strikeDistance = spot.flatMap(price -> relative(terms.strike(), price))
                .map(share -> share.subtract(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP));
        Optional<BigDecimal> spread = candidate.quote().spread();

        if (!profile.allowed().contains(terms.type())) {
            rejections.add(Finding.blocking(DerivativeCodes.TYPE_NOT_ALLOWED, "Produktart „" + terms.type().label() + "“ ist im Profil nicht zugelassen."));
        }
        valuation.findings().stream().filter(Finding::blocks).forEach(rejections::add);
        valuation.findings().stream().filter(finding -> !finding.blocks()).forEach(hints::add);
        if (days.isPresent() && days.get() < (long) profile.targetDays() + profile.timeBufferDays()) {
            rejections.add(Finding.blocking(DerivativeCodes.TERM_TOO_SHORT, "Restlaufzeit " + days.get() + " Tage; verlangt sind mindestens "
                    + (profile.targetDays() + profile.timeBufferDays()) + " (Ziel " + profile.targetDays() + " plus Puffer " + profile.timeBufferDays() + ")."));
        }
        if (candidate.quote().ask().known().isEmpty() || candidate.quote().bid().known().isEmpty()) {
            rejections.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Geld- oder Briefkurs fehlt."));
        } else if (!candidate.quote().tradable()) {
            rejections.add(Finding.blocking(Finding.Codes.DATA_STALE, "Geld- und Briefkurs sind nicht aktuell; kein neuer Entwurf auf diesem Stand."));
        }
        boolean comparable = comparable(candidate, reference, spot.orElse(null), hints);

        // Calculate the per-piece paths once; quantity and fees are applied per size below.
        List<ScenarioEngine.PiecePath> paths = new ArrayList<>();
        if (candidate.quote().ask().known().isPresent() && !Finding.anyBlocks(valuation.findings())) {
            for (Scenario scenario : scenarios) {
                engine.piecePath(candidate, inputs, scenario, new ArrayList<>()).ifPresent(paths::add);
            }
        }
        if (paths.isEmpty() || paths.get(0).bid()[paths.get(0).lastDay()] == null) {
            if (rejections.isEmpty()) {
                rejections.add(Finding.blocking(Finding.Codes.NOT_AVAILABLE, "Für dieses Produkt lässt sich kein Zielszenario rechnen."));
            }
            return new ProductAssessment(candidate, valuation, bucket, daysFromTarget, strikeDistance, spread, null, null, null, null, null,
                    null, null, List.of(), List.of(), comparable, ScenarioEngine.distinct(rejections), ScenarioEngine.distinct(hints));
        }

        String currency = ScenarioEngine.currency(candidate);
        BigDecimal ask = candidate.quote().ask().value();
        BigDecimal step = candidate.quantityStep() == null || candidate.quantityStep().signum() <= 0 ? BigDecimal.ONE : candidate.quantityStep();
        BigDecimal minimum = candidate.minimumQuantity() == null || candidate.minimumQuantity().signum() <= 0 ? step : candidate.minimumQuantity();
        minimum = ceilToStep(minimum, step);

        Optional<BigDecimal> maxQuantity = maxQuantity(profile, candidate, inputs, paths, ask, step, minimum, currency, rejections, hints);
        Optional<BigDecimal> minTarget = minTargetQuantity(profile, candidate, inputs, paths.get(0), ask, step, minimum, currency, rejections);
        if (minTarget.isPresent() && maxQuantity.isPresent() && minTarget.get().compareTo(maxQuantity.get()) > 0) {
            BigDecimal reachable = engine.settle(candidate, inputs, paths.get(0), maxQuantity.get()).resultAtTarget().map(Money::amount).orElse(BigDecimal.ZERO);
            BigDecimal gap = profile.minNetProfit().amount().subtract(reachable);
            rejections.add(Finding.blocking(DerivativeCodes.TARGET_NEEDS_MORE, "Für den Mindestgewinn wären " + minTarget.get().toPlainString()
                    + " Stück nötig, zulässig sind höchstens " + maxQuantity.get().toPlainString() + ". Mit der zulässigen Menge fehlen am Ziel "
                    + ScenarioEngine.cents(gap).toPlainString() + " " + currency + "."));
        }
        Optional<BigDecimal> chosen = minTarget.isPresent() && (maxQuantity.isEmpty() || minTarget.get().compareTo(maxQuantity.get()) <= 0)
                ? minTarget : maxQuantity;
        if (chosen.isEmpty()) {
            return new ProductAssessment(candidate, valuation, bucket, daysFromTarget, strikeDistance, spread, minTarget, maxQuantity, null, null,
                    null, null, null, List.of(), List.of(), comparable, ScenarioEngine.distinct(rejections), ScenarioEngine.distinct(hints));
        }

        BigDecimal quantity = chosen.get();
        List<ScenarioResult> results = paths.stream().map(path -> engine.settle(candidate, inputs, path, quantity)).toList();
        ScenarioResult base = results.get(0);
        if (Finding.contains(base.findings(), DerivativeCodes.GROSS_ONLY)) {
            hints.add(Finding.warning(DerivativeCodes.GROSS_ONLY, "Gebühren unbekannt: Die Ergebnisse sind Bruttowerte ohne Orderkosten, nicht kostenfrei."));
        }
        results.stream().flatMap(result -> result.findings().stream())
                .filter(finding -> finding.code().equals(DerivativeCodes.KNOCKED_OUT)).findFirst().ifPresent(hints::add);
        BigDecimal volume = quantity.multiply(ask);
        List<FeeQuote> fees = new ArrayList<>();
        fees.add(engine.feeQuote(candidate, inputs, OrderDraft.Side.BUY, quantity, volume, currency));
        Double targetBid = paths.get(0).bid()[paths.get(0).lastDay()];
        if (paths.get(0).settledFrom() < 0) {
            fees.add(engine.feeQuote(candidate, inputs, OrderDraft.Side.SELL, quantity,
                    ScenarioEngine.cents(quantity.multiply(BigDecimal.valueOf(targetBid))), currency));
        }
        return new ProductAssessment(candidate, valuation, bucket, daysFromTarget, strikeDistance, spread, minTarget, maxQuantity, chosen,
                Optional.of(new Money(ScenarioEngine.cents(volume), currency)), base.resultAtTarget(), base.interimLoss(), worstLoss(results, currency),
                fees, results, comparable, ScenarioEngine.distinct(rejections), ScenarioEngine.distinct(hints));
    }

    /** Find the largest quantity the budget, the quoted sizes and the stress limit allow. */
    private Optional<BigDecimal> maxQuantity(ValuationProfile profile, ProductCandidate candidate, MarketInputs inputs,
                                             List<ScenarioEngine.PiecePath> paths, BigDecimal ask, BigDecimal step, BigDecimal minimum,
                                             String currency, List<Finding> rejections, List<Finding> hints) {
        if (profile.riskBudget() == null) return Optional.empty();
        BigDecimal budget = profile.riskBudget().amount();
        BigDecimal quantity = floorToStep(budget.divide(ask, 0, RoundingMode.FLOOR), step);
        // Step down until purchase volume plus purchase fee fit the budget; the fee may depend on the volume.
        for (int i = 0; i < MAX_SEARCH_STEPS && quantity.compareTo(minimum) >= 0; i++) {
            BigDecimal volume = quantity.multiply(ask);
            BigDecimal fee = engine.feeQuote(candidate, inputs, OrderDraft.Side.BUY, quantity, volume, currency).total()
                    .map(Money::amount).orElse(BigDecimal.ZERO);
            if (volume.add(fee).compareTo(budget) <= 0) break;
            BigDecimal excess = volume.add(fee).subtract(budget);
            quantity = quantity.subtract(ceilToStep(excess.divide(ask, 0, RoundingMode.CEILING).max(step), step));
        }
        for (var size : List.of(candidate.quote().askSize(), candidate.quote().bidSize())) {
            Optional<BigDecimal> quoted = size.known().filter(value -> value.signum() > 0).map(value -> floorToStep(value, step));
            if (quoted.isPresent() && quoted.get().compareTo(quantity) < 0) {
                quantity = quoted.get();
                hints.add(Finding.info(DerivativeCodes.SIZE_CAPPED_BY_QUOTE, "Die Menge ist auf das gestellte Geld- bzw. Briefvolumen von "
                        + quoted.get().toPlainString() + " Stück begrenzt."));
            }
        }
        if (quantity.compareTo(minimum) < 0) {
            rejections.add(Finding.blocking(DerivativeCodes.BUDGET_TOO_SMALL, "Das Budget von " + budget.toPlainString() + " " + currency
                    + " reicht nicht für die kleinste handelbare Menge von " + minimum.toPlainString() + " Stück."));
            return Optional.empty();
        }
        BigDecimal limit = profile.maxStressLoss() == null ? budget : profile.maxStressLoss().amount();
        for (int i = 0; i < MAX_SEARCH_STEPS; i++) {
            BigDecimal size = quantity;
            Optional<Money> worst = worstLoss(paths.stream().map(path -> engine.settle(candidate, inputs, path, size)).toList(), currency);
            if (worst.isEmpty() || worst.get().amount().compareTo(limit) <= 0) return Optional.of(quantity);
            BigDecimal scaled = floorToStep(quantity.multiply(limit).divide(worst.get().amount(), 0, RoundingMode.FLOOR), step);
            quantity = scaled.min(quantity.subtract(step));
            if (quantity.compareTo(minimum) < 0) break;
        }
        rejections.add(Finding.blocking(DerivativeCodes.STRESS_LIMIT, "Schon die kleinste handelbare Menge verliert im ungünstigsten Szenario mehr als "
                + limit.toPlainString() + " " + currency + "."));
        return Optional.empty();
    }

    /** Find the smallest tradable quantity whose net result at the target reaches the profile's minimum profit. */
    private Optional<BigDecimal> minTargetQuantity(ValuationProfile profile, ProductCandidate candidate, MarketInputs inputs,
                                                   ScenarioEngine.PiecePath base, BigDecimal ask, BigDecimal step, BigDecimal minimum,
                                                   String currency, List<Finding> rejections) {
        BigDecimal gainPerPiece = BigDecimal.valueOf(base.bid()[base.lastDay()]).subtract(ask);
        if (gainPerPiece.signum() <= 0) {
            rejections.add(Finding.blocking(DerivativeCodes.TARGET_NOT_REACHED, base.terminated()
                    ? "Das Produkt endet auf dem Weg zum Ziel an der Barriere."
                    : "Am Kursziel liegt der Verkaufswert je Stück nicht über dem Briefkurs; das Ziel bringt keinen Gewinn."));
            return Optional.empty();
        }
        if (profile.minNetProfit() == null) return Optional.of(minimum);
        BigDecimal wanted = profile.minNetProfit().amount();
        BigDecimal quantity = ceilToStep(wanted.divide(gainPerPiece, 0, RoundingMode.CEILING), step).max(minimum);
        // Fees jump at volume thresholds, so re-price every size instead of solving one linear equation.
        for (int i = 0; i < MAX_SEARCH_STEPS; i++) {
            BigDecimal result = engine.settle(candidate, inputs, base, quantity).resultAtTarget().map(Money::amount).orElse(null);
            if (result == null) return Optional.empty();
            if (result.compareTo(wanted) >= 0) return Optional.of(quantity);
            BigDecimal costs = quantity.multiply(gainPerPiece).subtract(result);
            BigDecimal next = ceilToStep(wanted.add(costs).divide(gainPerPiece, 0, RoundingMode.CEILING), step);
            quantity = next.max(quantity.add(step));
        }
        rejections.add(Finding.blocking(DerivativeCodes.TARGET_NOT_REACHED, "Der Mindestgewinn von " + wanted.toPlainString() + " " + currency
                + " ist nach Kosten mit keiner sinnvollen Stückzahl erreichbar."));
        return Optional.empty();
    }

    private static Optional<Money> worstLoss(List<ScenarioResult> results, String currency) {
        BigDecimal worst = null;
        for (ScenarioResult result : results) {
            for (Optional<Money> loss : List.of(result.interimLoss(), result.lossWithoutRecovery())) {
                if (loss.isPresent() && (worst == null || loss.get().amount().compareTo(worst) > 0)) worst = loss.get().amount();
            }
        }
        return worst == null ? Optional.empty() : Optional.of(new Money(worst.max(BigDecimal.ZERO), currency));
    }

    /**
     * Tell whether a candidate differs from the reference in its term only: same kind, underlying
     * and currencies, strike and cap width similar relative to the underlying. Otherwise no isolated
     * maturity effect can be read from the pair.
     */
    private static boolean comparable(ProductCandidate candidate, ProductCandidate reference, BigDecimal spot, List<Finding> hints) {
        if (reference == null || spot == null) return false;
        if (reference == candidate) {
            hints.add(Finding.info(DerivativeCodes.REFERENCE, "Vergleichsmaßstab: kürzeste Laufzeit, die Ziel und Zeitpuffer abdeckt."));
            return true;
        }
        DerivativeTerms mine = candidate.terms();
        DerivativeTerms other = reference.terms();
        List<String> differences = new ArrayList<>();
        if (mine.type() != other.type()) differences.add("Produktart");
        if (mine.underlying().isPresent() && other.underlying().isPresent() && !mine.underlying().equals(other.underlying())) differences.add("Basiswert");
        if (!mine.underlyingCurrency().equalsIgnoreCase(other.underlyingCurrency()) || mine.quanto() != other.quanto()) differences.add("Währung");
        if (differs(relative(mine.strike(), spot), relative(other.strike(), spot))) differences.add("Basispreis");
        if (differs(mine.capWidth().flatMap(width -> relative(width, spot)), other.capWidth().flatMap(width -> relative(width, spot)))) {
            differences.add("Cap-Breite");
        }
        if (mine.ratio() != null && other.ratio() != null && mine.ratio().compareTo(other.ratio()) != 0) {
            hints.add(Finding.info(DerivativeCodes.NOT_COMPARABLE, "Anderes Bezugsverhältnis als das Vergleichsprodukt; Stückzahlen sind nicht direkt vergleichbar."));
        }
        if (differences.isEmpty()) return true;
        hints.add(Finding.warning(DerivativeCodes.NOT_COMPARABLE, "Abweichend vom Vergleichsprodukt " + other.product().label() + ": "
                + String.join(", ", differences) + ". Ein isolierter Laufzeiteffekt ist daraus nicht ablesbar."));
        return false;
    }

    private static boolean differs(Optional<BigDecimal> left, Optional<BigDecimal> right) {
        if (left.isEmpty() && right.isEmpty()) return false;
        if (left.isEmpty() || right.isEmpty()) return true;
        return left.get().subtract(right.get()).abs().compareTo(SIMILARITY_POINTS) > 0;
    }

    /** A level in percent of the underlying price. */
    private static Optional<BigDecimal> relative(BigDecimal level, BigDecimal spot) {
        if (level == null || spot == null || spot.signum() <= 0) return Optional.empty();
        return Optional.of(level.multiply(BigDecimal.valueOf(100)).divide(spot, 6, RoundingMode.HALF_UP));
    }

    static BigDecimal floorToStep(BigDecimal quantity, BigDecimal step) {
        return quantity.divide(step, 0, RoundingMode.FLOOR).multiply(step);
    }

    static BigDecimal ceilToStep(BigDecimal quantity, BigDecimal step) {
        return quantity.divide(step, 0, RoundingMode.CEILING).multiply(step);
    }
}
