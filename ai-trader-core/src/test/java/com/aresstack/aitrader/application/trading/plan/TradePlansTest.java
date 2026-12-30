package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Plans grow by versions only; what was written stays readable as it was. */
class TradePlansTest {
    /** A clock the test moves forward by hand. */
    private static final class MovingClock extends Clock {
        private Instant now = TradingFixtures.NOW;

        @Override public ZoneId getZone() { return TradingFixtures.ZONE; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration by) { now = now.plus(by); }
    }

    private final MovingClock clock = new MovingClock();
    private final TradePlanStore store = TradePlanStore.inMemory();
    private final TradingData data = TradingData.unavailable(TradingMode.DEMO, "Test");

    private TradePlans plans() {
        return PlanModule.plans(TradingEnvironment.forTest(TradingMode.DEMO, clock), store, data);
    }

    private static Thesis withDeadline(Thesis thesis, LocalDate deadline) {
        return new Thesis(thesis.event(), thesis.publishedAt(), thesis.noticedAt(), thesis.source(), thesis.overreaction(),
                thesis.persistingAssumption(), thesis.invalidation(), thesis.counterArguments(), thesis.direction(),
                thesis.expectedMovePercent(), thesis.targetPrice(), deadline, thesis.marketRegime(), thesis.maxHoldingDays(), thesis.origin());
    }

    @Test void openWritesTheFirstVersionAndKeepsItAcrossARestart() {
        TradePlans plans = plans();
        List<TradePlan> heard = new ArrayList<>();
        plans.onChange(heard::add);
        TradePlan plan = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.NEWS);
        assertEquals(1, plan.versions().size());
        assertEquals(ThesisState.ACTIVE, plan.current().state());
        assertEquals(TradingFixtures.NOW, plan.current().createdAt());
        assertEquals(TradingMode.DEMO, plan.mode());
        assertTrue(plan.underlying().isEmpty(), "an unresolved underlying is not guessed");
        assertEquals(List.of(plan), heard);
        // A new service on the same store sees the same plan.
        assertEquals(List.of(plan), plans().plans());
    }

    @Test void revisionAppendsAndNeverOverwrites() {
        TradePlans plans = plans();
        TradePlan opened = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.CHART);
        clock.advance(Duration.ofHours(1));
        Thesis extended = withDeadline(TradingFixtures.thesis(), LocalDate.of(2026, 4, 30));
        TradePlan revised = plans.revise(opened.id(), PlanChange.thesis(extended), "Quartalszahlen abwarten");

        assertEquals(2, revised.versions().size());
        assertEquals(opened.current(), revised.version(1).orElseThrow(), "the first forecast stands as written");
        assertEquals("Quartalszahlen abwarten", revised.current().reason());
        assertEquals(LocalDate.of(2026, 4, 30), revised.current().thesis().deadline());
        // A replay reads what was in force at the time.
        assertEquals(LocalDate.of(2026, 3, 23), revised.versionAt(TradingFixtures.NOW.plus(Duration.ofMinutes(30))).orElseThrow().thesis().deadline());
        assertTrue(revised.versionAt(TradingFixtures.NOW.minusSeconds(1)).isEmpty());
    }

    @Test void changedThesisStateOrProductNeedsAReason() {
        TradePlans plans = plans();
        TradePlan plan = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.CHART);
        Thesis extended = withDeadline(TradingFixtures.thesis(), LocalDate.of(2026, 4, 30));
        assertThrows(IllegalArgumentException.class, () -> plans.revise(plan.id(), PlanChange.thesis(extended), " "));
        assertThrows(IllegalArgumentException.class, () -> plans.revise(plan.id(), PlanChange.state(ThesisState.REFUTED), null));
        // The first product needs none; replacing it does.
        TradePlan withProduct = plans.revise(plan.id(), PlanChange.product(TradingFixtures.PRODUCT, TradingFixtures.discountCall(), null), "");
        assertEquals(TradingFixtures.PRODUCT, withProduct.current().product().orElseThrow());
        assertThrows(IllegalArgumentException.class,
                () -> plans.revise(plan.id(), PlanChange.product(TradingFixtures.SECOND_PRODUCT, null, null), ""));
        TradePlan swapped = plans.revise(plan.id(), PlanChange.product(TradingFixtures.SECOND_PRODUCT, null, null), "Längere Laufzeit");
        assertTrue(swapped.current().productTerms().isEmpty(), "terms of the old product do not carry over");
        assertEquals(3, swapped.versions().size());
        assertEquals(1, plans.plans().size());
    }

    @Test void passedDeadlineBecomesAVersionOfItsOwnAndAnExtensionReactivates() {
        DefaultTradePlans plans = (DefaultTradePlans) plans();
        TradePlan plan = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.CHART);
        assertTrue(plans.expireOverdue(LocalDate.of(2026, 3, 23)).isEmpty(), "the deadline day itself still counts");
        clock.advance(Duration.ofDays(22));
        List<TradePlan> expired = plans.expireOverdue(LocalDate.of(2026, 3, 24));
        assertEquals(1, expired.size());
        assertEquals(ThesisState.EXPIRED, expired.get(0).current().state());
        assertEquals(ThesisState.ACTIVE, expired.get(0).version(1).orElseThrow().state());
        assertTrue(plans.expireOverdue(LocalDate.of(2026, 3, 25)).isEmpty(), "expired once, not again");

        TradePlan extended = plans.revise(plan.id(), PlanChange.thesis(withDeadline(TradingFixtures.thesis(), LocalDate.of(2026, 4, 30))),
                "Ereignis verschoben");
        assertEquals(ThesisState.ACTIVE, extended.current().state());
        assertEquals(3, extended.versions().size());
    }

    @Test void levelsAreKeptThroughEveryOtherChange() {
        TradePlans plans = plans();
        TradePlan plan = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.CHART);
        assertTrue(plan.current().levels().isEmpty(), "nothing is made up");
        PlanLevels levels = new PlanLevels(new BigDecimal("100"), new BigDecimal("95"), new BigDecimal("110"), "EUR", "", Money.eur("50"), new BigDecimal("10"));
        // Moving a stop is everyday business, no forecast is changed by it.
        plans.revise(plan.id(), PlanChange.levels(levels), "");
        TradePlan entered = plans.revise(plan.id(), PlanChange.thesis(withDeadline(TradingFixtures.thesis(), LocalDate.of(2026, 4, 30))), "Quartalszahlen abwarten");
        assertEquals(levels, entered.current().levels().orElseThrow());
        assertEquals(2, levels.chancePerRisk(), 1e-9);

        // Ten pieces were ten shares; of a warrant it would be another trade altogether.
        TradePlan withWarrant = plans.revise(plan.id(), PlanChange.product(TradingFixtures.PRODUCT, TradingFixtures.discountCall(), null), "");
        assertEquals(levels.withQuantity(null), withWarrant.current().levels().orElseThrow());
        plans.revise(plan.id(), PlanChange.levels(levels.withQuantity(new BigDecimal("400"))), "");
        TradePlan same = plans.revise(plan.id(), PlanChange.product(TradingFixtures.PRODUCT, TradingFixtures.discountCall(), null), "");
        assertEquals(new BigDecimal("400"), same.current().levels().orElseThrow().quantity(), "the same product again keeps its number of pieces");
    }

    @Test void onlyLevelsThatMakeSenseAreTaken() {
        BigDecimal low = new BigDecimal("95"), middle = new BigDecimal("100"), high = new BigDecimal("110");
        assertEquals("Der Stopp muss unter dem Einstieg liegen.", assertThrows(IllegalArgumentException.class,
                () -> new PlanLevels(middle, high, high, "EUR", "", null, null)).getMessage());
        assertEquals("Das Ziel muss über dem Einstieg liegen.", assertThrows(IllegalArgumentException.class,
                () -> new PlanLevels(middle, low, middle, "EUR", "", null, null)).getMessage());
        assertTrue(new PlanLevels(middle, low, high, null, null, null, BigDecimal.ZERO).pieces().isEmpty());
    }

    @Test void plansAreListedMostRecentlyChangedFirst() {
        TradePlans plans = plans();
        TradePlan first = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.CHART);
        clock.advance(Duration.ofMinutes(5));
        TradePlan second = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.FINDER);
        assertEquals(List.of(second.id(), first.id()), plans.plans().stream().map(TradePlan::id).toList());
        clock.advance(Duration.ofMinutes(5));
        plans.revise(first.id(), PlanChange.state(ThesisState.REFUTED), "Prognose gesenkt");
        assertEquals(List.of(first.id(), second.id()), plans.plans().stream().map(TradePlan::id).toList());
        assertThrows(IllegalArgumentException.class,
                () -> plans.revise(new com.aresstack.aitrader.domain.trading.PlanId("unbekannt"), PlanChange.state(ThesisState.CLOSED), "x"));
    }

    @Test void holdingTimeForTheEventCalendarEndsAtTheEarlierOfDeadlineAndHoldingDays() {
        TradePlans plans = plans();
        TradePlan plan = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.CHART);
        // Fifteen trading days after Monday 2026-03-02 is Monday 2026-03-23, which is also the deadline.
        var holding = PlanHolding.of(plan, TradingFixtures.NOW, TradingFixtures.calendar());
        assertEquals(TradingFixtures.NOW, holding.entry());
        assertEquals(Instant.parse("2026-03-23T16:30:00Z"), holding.exitLatest());
        // A deadline before the end of the holding time ends the span earlier.
        clock.advance(Duration.ofMinutes(1));
        TradePlan shorter = plans.revise(plan.id(), PlanChange.thesis(withDeadline(TradingFixtures.thesis(), LocalDate.of(2026, 3, 10))), "Termin vorgezogen");
        assertEquals(Instant.parse("2026-03-10T16:30:00Z"), PlanHolding.of(shorter, clock.instant(), TradingFixtures.calendar()).exitLatest());
        // Read at the original entry the original version still applies.
        assertEquals(Instant.parse("2026-03-23T16:30:00Z"), PlanHolding.of(shorter, TradingFixtures.NOW, TradingFixtures.calendar()).exitLatest());
        assertEquals("Demo Industrie AG", PlanHolding.subject(plan).name());
    }
}
