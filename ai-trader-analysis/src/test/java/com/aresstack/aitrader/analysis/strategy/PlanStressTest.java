package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.derivative.DerivativeFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.plan.PlanModule;
import com.aresstack.aitrader.application.trading.plan.PlanStress;
import com.aresstack.aitrader.application.trading.plan.TradePlanStore;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The stress loss of a plan from the derivative scenarios, held against the plan's limits. */
class PlanStressTest {
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE));
    private final DerivativeAnalysis derivatives = DerivativeModule.create(environment, CostPlanning.unavailable("Test"));
    private final TradePlans plans = PlanModule.plans(environment, TradePlanStore.inMemory(), TradingData.unavailable(TradingMode.DEMO, "Test"));
    private final ProductCandidate candidate = DerivativeFixtures.ladder().get(1);
    private final BigDecimal quantity = new BigDecimal("1000");

    private TradePlan plan(ValuationProfile profile, RiskLimits limits) {
        TradePlan opened = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.FINDER);
        return plans.revise(opened.id(), new PlanChange(null, null, null, candidate.terms().product(), candidate.terms(), profile, null, null, limits), "");
    }

    private static ValuationProfile profile(Money maxStressLoss) {
        ValuationProfile base = DerivativeFixtures.profile();
        return new ValuationProfile(base.targetUnderlying(), base.targetDays(), base.minNetProfit(), base.riskBudget(), maxStressLoss,
                base.timeBufferDays(), base.feeProfile(), base.allowed());
    }

    @Test void theWorstScenarioIsShownAndStaysWithinTheRiskBudget() {
        PlanStress stress = PlanStress.of(plan(profile(null), null), derivatives, candidate, DerivativeFixtures.inputs(), quantity);
        assertTrue(stress.loss().orElseThrow().signum() > 0);
        assertEquals(Money.eur("2000"), stress.limit().orElseThrow());
        assertEquals("Risikobudget", stress.limitOrigin());
        assertTrue(stress.withinLimit());
        assertFalse(Finding.contains(stress.findings(), PlanStress.EXCEEDED));
        assertFalse(stress.results().isEmpty());
        // The shown loss is the largest one of all scenarios.
        stress.results().forEach(result -> {
            result.interimLoss().ifPresent(loss -> assertTrue(loss.compareTo(stress.loss().get()) <= 0));
            result.lossWithoutRecovery().ifPresent(loss -> assertTrue(loss.compareTo(stress.loss().get()) <= 0));
        });
        assertTrue(stress.worst().isPresent());
    }

    @Test void aLossAboveThePlansOwnLimitBlocksThePurchaseAndThePlanLimitOutranksTheProfile() {
        PlanStress byProfile = PlanStress.of(plan(profile(Money.eur("10")), null), derivatives, candidate, DerivativeFixtures.inputs(), quantity);
        assertFalse(byProfile.withinLimit());
        assertTrue(byProfile.findings().stream().anyMatch(finding -> finding.code().equals(PlanStress.EXCEEDED) && finding.severity() == Finding.Severity.BLOCKING));
        assertEquals("Verlustgrenze des Bewertungsprofils", byProfile.limitOrigin());

        PlanStress byPlan = PlanStress.of(plan(profile(Money.eur("10")), new RiskLimits(null, null, Money.eur("5000"))), derivatives, candidate,
                DerivativeFixtures.inputs(), quantity);
        assertEquals("Verlustgrenze des Plans", byPlan.limitOrigin());
        assertTrue(byPlan.withinLimit());

        // A tenth of the size stays within the small limit only if its loss does; the check follows the size.
        PlanStress small = PlanStress.of(plan(profile(Money.eur("10")), null), derivatives, candidate, DerivativeFixtures.inputs(), BigDecimal.ONE);
        assertTrue(small.loss().orElseThrow().compareTo(byProfile.loss().orElseThrow()) < 0);
    }

    @Test void withoutProfilePriceOrSizeTheLossIsUnknownAndNeverCountsAsWithinTheLimit() {
        PlanStress noProfile = PlanStress.of(plan(null, null), derivatives, candidate, DerivativeFixtures.inputs(), quantity);
        assertTrue(noProfile.loss().isEmpty());
        assertTrue(Finding.contains(noProfile.findings(), PlanStress.UNKNOWN));
        assertFalse(noProfile.withinLimit());

        MarketInputs noPrice = new MarketInputs(Sourced.unavailable("", "fehlt"), null, null, null, TradingFixtures.NOW);
        PlanStress noScenario = PlanStress.of(plan(profile(null), null), derivatives, candidate, noPrice, quantity);
        assertTrue(noScenario.loss().isEmpty());
        assertTrue(Finding.contains(noScenario.findings(), PlanStress.UNKNOWN));
        assertFalse(noScenario.withinLimit());

        PlanStress noSize = PlanStress.of(plan(profile(null), null), derivatives, candidate, DerivativeFixtures.inputs(), null);
        assertTrue(Finding.contains(noSize.findings(), PlanStress.UNKNOWN));
        assertFalse(noSize.withinLimit());
    }
}
