package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From what stands in the window to a kept version and back. */
class PlanDraftTest {
    private static final LocalDate END = LocalDate.of(2026, 3, 27);
    private static final PlanLevels LEVELS = new PlanLevels(new BigDecimal("182.40"), new BigDecimal("175.10"), new BigDecimal("198.5"), "USD", "NYSE",
            Money.eur("100"), new BigDecimal("850"));
    private static final PlanDraft DRAFT = new PlanDraft("Der Markt übertreibt die Zahlen. ", "Demo-Meldung", null, 20, LEVELS,
            TradingFixtures.PRODUCT, TradingFixtures.referenceTerms(), null, List.of(), null);

    private final TradePlans plans = PlanModule.plans(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE)),
            TradePlanStore.inMemory(), TradingData.unavailable(TradingMode.DEMO, "Test"));

    private TradePlan opened() {
        return plans.open(TradingFixtures.UNDERLYING, DRAFT.thesis(null, TradingFixtures.NOW, END), TradePlan.OpenedFrom.CHART, DRAFT.opening());
    }

    @Test void aSentenceAndThePricesAreEnough() {
        PlanDraft empty = new PlanDraft("", "", null, 20, null, null, null, null, List.of(), null);
        assertTrue(empty.missing().orElseThrow().contains("ein Satz"));
        assertTrue(empty.withIdea("Zahlen besser als erwartet").missing().orElseThrow().contains("Stopp"));
        assertTrue(empty.withIdea("Zahlen besser als erwartet").withLevels(LEVELS).missing().isEmpty());
    }

    @Test void aNewPlanIsCompleteInItsFirstVersion() {
        TradePlan plan = opened();
        assertEquals(1, plan.versions().size());
        PlanVersion version = plan.current();
        assertEquals("Der Markt übertreibt die Zahlen.", version.thesis().event());
        assertEquals(new BigDecimal("8.8"), version.thesis().expectedMovePercent());
        assertEquals(LEVELS.target(), version.thesis().targetPrice());
        assertEquals(END, version.thesis().deadline());
        assertEquals(LEVELS, version.levels().orElseThrow());
        assertEquals(TradingFixtures.PRODUCT, version.product().orElseThrow());
        assertEquals(TradingFixtures.referenceTerms(), version.productTerms().orElseThrow());
        assertEquals(DRAFT, PlanDraft.of(version), "it reads back as it was written");
    }

    @Test void nothingChangedIsNoNewVersion() {
        PlanVersion version = opened().current();
        PlanDraft same = PlanDraft.of(version).withLevels(new PlanLevels(new BigDecimal("182.4"), new BigDecimal("175.1000"), new BigDecimal("198.50"),
                "USD", "NYSE", Money.eur("100.00"), new BigDecimal("850.0")));
        Thesis thesis = same.thesis(version.thesis(), TradingFixtures.NOW.plusSeconds(60), END);
        assertSame(version.thesis(), thesis);
        assertTrue(same.change(version, thesis).isEmpty());
    }

    @Test void theReasonSaysByItselfWhatChanged() {
        TradePlan plan = opened();
        PlanVersion version = plan.current();
        PlanDraft moved = PlanDraft.of(version).withLevels(LEVELS.withStop(new BigDecimal("178")).withQuantity(new BigDecimal("1200")));
        assertEquals("Stopp 175,10 → 178, Stückzahl 850 → 1.200", moved.reason(version));
        Thesis thesis = moved.thesis(version.thesis(), TradingFixtures.NOW, END);
        var change = moved.change(version, thesis).orElseThrow();
        assertNull(change.thesis(), "the target is the same, so is the thesis");
        assertNull(change.product());
        TradePlan revised = plans.revise(plan.id(), change, moved.reason(version));
        assertEquals(new BigDecimal("178"), revised.current().levels().orElseThrow().stop());

        PlanDraft other = moved.withIdea("Die Zahlen waren nur ein Einmaleffekt").withHoldingDays(10).withProduct(TradingFixtures.UNDERLYING, null)
                .withReasoning(new PlanDraft.Reasoning("", "", "Neue Gewinnwarnung", List.of(" ", "Schwacher Markt"), "", ""));
        assertEquals("Idee neu formuliert, Haltedauer 20 → 10 Handelstage, Produkt: " + TradingFixtures.UNDERLYING.label() + ", Begründung geändert",
                other.reason(revised.current()));
        var second = other.change(revised.current(), other.thesis(revised.current().thesis(), TradingFixtures.NOW, END.minusDays(14))).orElseThrow();
        TradePlan last = plans.revise(plan.id(), second, other.reason(revised.current()));
        assertTrue(last.current().productTerms().isEmpty(), "the terms belonged to the warrant");
        assertEquals(new BigDecimal("1200"), last.current().levels().orElseThrow().quantity(), "the draft says the number for the new product itself");
        assertEquals(List.of("Schwacher Markt"), last.current().thesis().counterArguments());
    }

    @Test void aPlanFromBeforeThePricesKeepsWhatItSaid() {
        TradePlan old = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.NEWS);
        PlanDraft draft = PlanDraft.of(old.current());
        assertNull(draft.levels());
        Thesis thesis = draft.thesis(old.current().thesis(), TradingFixtures.NOW, old.current().thesis().deadline());
        assertTrue(draft.change(old.current(), thesis).isEmpty());
        assertEquals(old.current().thesis(), thesis);
    }
}
