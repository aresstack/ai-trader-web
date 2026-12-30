package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.Scenario;
import com.aresstack.aitrader.domain.trading.derivative.ScenarioResult;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * The stress loss of a plan: the largest loss of a position of a given size over the standard
 * scenarios of the plan's profile, after purchase and sale costs, held against the plan's risk
 * budget. A conditional calculation, not a forecast. It restricts new risk only: a finding from
 * here concerns the purchase and its size, never a sale.
 *
 * @param worst    the scenario with the largest loss; empty when none could be calculated
 * @param loss     that loss as a positive amount; empty when unknown
 * @param limit    the amount it is held against; empty when the plan names none
 * @param limitOrigin which figure of the plan the limit is, in words
 * @param results  every scenario that was run, in the order of the derivative analysis
 */
public record PlanStress(Optional<Scenario> worst, Optional<Money> loss, Optional<Money> limit, String limitOrigin,
                         List<ScenarioResult> results, List<Finding> findings) {
    /** The stress loss is above the plan's limit; blocks a purchase of this size. */
    public static final String EXCEEDED = "PLAN_STRESS_LOSS_EXCEEDED";
    /** No stress loss could be calculated; the risk is unknown, not zero. */
    public static final String UNKNOWN = "PLAN_STRESS_LOSS_UNKNOWN";
    /** The plan names no amount to hold the stress loss against. */
    public static final String NO_LIMIT = "PLAN_STRESS_NO_LIMIT";

    public PlanStress {
        results = List.copyOf(results);
        findings = List.copyOf(findings);
    }

    /** True only when a loss and a limit are known and the loss stays within the limit. */
    public boolean withinLimit() {
        return loss.isPresent() && limit.isPresent() && loss.get().compareTo(limit.get()) <= 0;
    }

    /** For a product and a limit in the same currency. */
    public static PlanStress of(TradePlan plan, DerivativeAnalysis derivatives, ProductCandidate candidate, MarketInputs inputs,
                                BigDecimal quantity) {
        return of(plan, derivatives, candidate, inputs, quantity, (from, to) -> Sourced.unavailable("", "Kein Wechselkurs."));
    }

    /**
     * @param candidate the plan's product with its frozen quote
     * @param quantity  pieces to buy
     * @param rates     what one unit of the first currency costs in the second one; the loss is told in the currency of
     *                  the limit, without a limit in euro
     */
    public static PlanStress of(TradePlan plan, DerivativeAnalysis derivatives, ProductCandidate candidate, MarketInputs inputs,
                                BigDecimal quantity, BiFunction<String, String, Sourced<BigDecimal>> rates) {
        PlanVersion version = plan.current();
        List<Finding> findings = new ArrayList<>();
        // A plan that names its prices needs no profile of its own; its allowed loss is meant for the stop, not for a dip.
        Optional<ValuationProfile> profile = version.profile().or(() -> profile(version));
        Optional<Money> limit = Optional.empty();
        String origin = "";
        if (version.limits().maxStressLossPerPlan() != null) {
            limit = Optional.of(version.limits().maxStressLossPerPlan());
            origin = "Verlustgrenze des Plans";
        } else if (profile.isPresent() && profile.get().maxStressLoss() != null) {
            limit = Optional.of(profile.get().maxStressLoss());
            origin = "Verlustgrenze des Bewertungsprofils";
        } else if (profile.isPresent() && profile.get().riskBudget() != null) {
            limit = Optional.of(profile.get().riskBudget());
            origin = "Risikobudget";
        }
        if (profile.isEmpty()) {
            findings.add(Finding.warning(UNKNOWN, "Der Plan hat kein Bewertungsprofil mit Kursziel und Zeitraum; ohne Szenarien ist der Stressverlust unbekannt."));
            return new PlanStress(Optional.empty(), Optional.empty(), limit, origin, List.of(), findings);
        }
        if (quantity == null || quantity.signum() <= 0) {
            findings.add(Finding.warning(UNKNOWN, "Ohne Stückzahl gibt es keinen Stressverlust."));
            return new PlanStress(Optional.empty(), Optional.empty(), limit, origin, List.of(), findings);
        }
        List<ScenarioResult> results = new ArrayList<>();
        Scenario worst = null;
        Money loss = null;
        int incomplete = 0;
        for (Scenario scenario : derivatives.standardScenarios(profile.get(), inputs)) {
            ScenarioResult result = derivatives.run(candidate, inputs, scenario, quantity);
            results.add(result);
            Money own = larger(result.interimLoss().orElse(null), result.lossWithoutRecovery().orElse(null));
            if (own == null) {
                incomplete++;
                continue;
            }
            if (loss == null || own.compareTo(loss) > 0) {
                loss = own;
                worst = scenario;
            }
            // Gross-only results and model gaps say how far the figure can be trusted.
            result.findings().stream().filter(finding -> finding.severity() != Finding.Severity.INFO)
                    .filter(finding -> !findings.contains(finding)).forEach(findings::add);
        }
        if (loss == null) {
            results.stream().flatMap(result -> result.findings().stream()).filter(finding -> !findings.contains(finding)).forEach(findings::add);
            findings.add(Finding.warning(UNKNOWN, results.isEmpty()
                    ? "Für das Profil ließ sich kein Szenario bilden (Kurs des Basiswerts fehlt); der Stressverlust ist unbekannt."
                    : "Kein Szenario ließ sich für dieses Produkt rechnen; der Stressverlust ist unbekannt, nicht null."));
            return new PlanStress(Optional.empty(), Optional.empty(), limit, origin, results, findings);
        }
        String home = limit.map(Money::currency).orElse("EUR");
        if (!loss.currency().equals(home)) {
            Sourced<BigDecimal> rate = rates.apply(loss.currency(), home);
            if (rate.available()) loss = new Money(loss.amount().multiply(rate.value()), home).toCents();
        }
        if (incomplete > 0) {
            findings.add(Finding.warning(UNKNOWN, incomplete + " von " + results.size() + " Szenarien ließen sich nicht rechnen; der ausgewiesene Stressverlust kann zu niedrig sein."));
        }
        if (limit.isEmpty() && version.profile().isPresent()) {
            findings.add(Finding.warning(NO_LIMIT, "Der Plan nennt weder Verlustgrenze noch Risikobudget; der Stressverlust von " + text(loss) + " wird gegen nichts geprüft."));
        } else if (limit.isPresent() && !limit.get().currency().equals(loss.currency())) {
            findings.add(Finding.warning(UNKNOWN, "Der Stressverlust steht in " + loss.currency() + ", " + origin + " in " + limit.get().currency()
                    + ". Ohne Wechselkurs lässt sich beides nicht vergleichen."));
            limit = Optional.empty();
        } else if (limit.isPresent() && loss.compareTo(limit.get()) > 0) {
            findings.add(Finding.blocking(EXCEEDED, "Der Stressverlust von " + text(loss) + " im Szenario „" + worst.label() + "“ liegt über "
                    + origin + " " + text(limit.get()) + ". Das betrifft den Kauf in dieser Größe, nie einen Verkauf."));
        }
        return new PlanStress(Optional.of(worst), Optional.of(loss), limit, origin, results, findings);
    }

    /** Target and time of a plan that was made without a valuation profile; empty when it names no prices either. */
    private static Optional<ValuationProfile> profile(PlanVersion version) {
        int days = version.thesis().maxHoldingDays();
        if (version.levels().isEmpty() || days <= 0) return Optional.empty();
        // Seven calendar days for five trading days.
        return Optional.of(new ValuationProfile(version.levels().get().target(), Math.max(1, Math.round(days * 7 / 5f)), Money.eur("0"), null, null, 0, "", null));
    }

    private static Money larger(Money a, Money b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.compareTo(b) >= 0 ? a : b;
    }

    private static String text(Money money) {
        return money.amount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " " + money.currency();
    }
}
